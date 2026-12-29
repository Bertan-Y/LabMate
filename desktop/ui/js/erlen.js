// LabMate Desktop — Sıvı Besiyeri Erlen Düzeneği İnteraktif WebView Modülü
(function () {
    'use strict';

    const DEFAULT_OD_TO_CFU = 8.0e8;
    const MCFARLAND_TO_CFU = 3.0e8;
    const DCW_TO_OD600 = 3.0;
    const CAPACITY_PRESETS = [100, 250, 500, 1000, 2000];
    const COLOR_SWATCHES = [
        '#EAB308', '#38BDF8', '#D97706', '#F59E0B',
        '#34D399', '#60A5FA', '#F97316', '#A855F7',
        '#EC4899', '#4FDBC8'
    ];
    const FALLBACK_PRESETS = [
        { name: 'LB Broth', color_hex: '#EAB308', category: 'BASE_MEDIA' },
        { name: 'M9 Minimal', color_hex: '#38BDF8', category: 'BASE_MEDIA' },
        { name: 'Terrific Broth (TB)', color_hex: '#D97706', category: 'BASE_MEDIA' },
        { name: 'TSB', color_hex: '#F59E0B', category: 'BASE_MEDIA' },
        { name: 'Nutrient Broth', color_hex: '#CA8A04', category: 'BASE_MEDIA' },
        { name: 'PBS Tampon (pH 7.4)', color_hex: '#60A5FA', category: 'BASE_MEDIA' },
        { name: 'Glukoz %20', color_hex: '#34D399', category: 'SUPPLEMENT' },
        { name: 'MRS Broth', color_hex: '#F97316', category: 'BASE_MEDIA' },
        { name: 'YPD Broth', color_hex: '#A855F7', category: 'BASE_MEDIA' }
    ];
    const STATUS_META = {
        PREPARED: { label: 'Hazırlandı', color: '#60a5fa', bg: 'rgba(96,165,250,0.14)' },
        INCUBATING: { label: 'İnkübasyonda', color: '#34d399', bg: 'rgba(52,211,153,0.14)' },
        PAUSED: { label: 'Duraklatıldı', color: '#facc15', bg: 'rgba(250,204,21,0.14)' },
        COMPLETED: { label: 'Tamamlandı', color: '#4fdbc8', bg: 'rgba(79,219,200,0.14)' },
        CONTAMINATED: { label: 'Kontamine', color: '#ff5451', bg: 'rgba(255,84,81,0.14)' }
    };
    const EVENT_META = {
        INITIAL_FILL: { label: 'Başlangıç Dolumu', color: '#60a5fa', bg: 'rgba(96,165,250,0.14)' },
        WITHDRAW: { label: 'Hacim / Örnek Çekimi', color: '#f97316', bg: 'rgba(249,115,22,0.14)' },
        ADD_MEDIA: { label: 'Besiyeri Ekleme', color: '#34d399', bg: 'rgba(52,211,153,0.14)' },
        AUTO_REPLENISH: { label: 'Çekim + Otomatik Tamamlama', color: '#4fdbc8', bg: 'rgba(79,219,200,0.14)' },
        TOP_UP: { label: 'Hedef Hacme Tamamlama', color: '#a855f7', bg: 'rgba(168,85,247,0.14)' }
    };
    const POP_FORMAT_LABELS = {
        OD600: 'OD600',
        CFU_ML: 'CFU/mL (a×10^b)',
        CELLS_ML: 'Hücre/mL (a×10^b)',
        LOG10_CFU: 'Log10 (CFU/mL)',
        MCFARLAND: 'McFarland',
        DCW_GL: 'Kuru Ağırlık (g/L)'
    };
    const WITHDRAW_PURPOSES = [
        'OD600 Ölçümü',
        'CFU Sayımı / Ekim',
        'Örnekleme / Analiz',
        'Pasajlama / Alt Kültür',
        'Ortam Yenileme',
        'Diğer'
    ];

    const state = {
        deneyId: '',
        deneyAd: '',
        erlenler: [],
        selectedId: null,
        activeSubTab: 'ortam', // 'ortam' | 'populasyon' | 'gecmis'
        showCreateForm: false,
        showEditForm: false,
        chartAxisMode: 'LOG10', // 'LOG10' | 'OD600'
        editingPopId: null,
        hazirBesiyerleri: FALLBACK_PRESETS.slice(),
        envanter: [],
        envanterLoadedPid: null,
        banner: null, // { type: 'error'|'success'|'info', text: '' }
        busy: false,
        // Alt sekme form durumları (yeniden çizimde korunması için)
        addMode: 'add', // 'add' | 'topup'
        withdrawAutoReplenish: false,
        sources: {
            create: { mode: 'preset', presetIdx: 0, customName: '', customColor: '#EAB308', invFilter: '', invId: '', invColor: '#4FDBC8' },
            replenish: { mode: 'preset', presetIdx: 0, customName: '', customColor: '#38BDF8', invFilter: '', invId: '', invColor: '#4FDBC8' },
            add: { mode: 'preset', presetIdx: 0, customName: '', customColor: '#34D399', invFilter: '', invId: '', invColor: '#4FDBC8' }
        },
        // Canvas animasyon durumu
        anim: {
            rafId: null,
            phase: 0,
            lastTs: 0,
            displayedFill: 0,
            displayedColor: { r: 234, g: 179, b: 8 },
            particles: [],
            flaskId: null
        },
        // Büyüme eğrisi hover noktaları
        chartPoints: [],
        chartHoverIdx: -1
    };

    // ── Yardımcılar ──────────────────────────────────────────────────────────

    function escHtml(s) {
        if (typeof window.escapeHtml === 'function') return window.escapeHtml(s);
        if (s === null || s === undefined) return '';
        return String(s)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;')
            .replace(/'/g, '&#39;');
    }

    function safeColor(hex, fallback) {
        const s = String(hex || '').trim();
        if (/^#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?$/.test(s)) return s;
        return fallback || '#38BDF8';
    }

    function parseNum(val, fallback) {
        if (val === null || val === undefined || val === '') return fallback;
        const n = Number(String(val).trim().replace(',', '.'));
        return Number.isFinite(n) ? n : fallback;
    }

    function clamp(v, lo, hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    function fmtNum(v, decimals) {
        const n = Number(v);
        if (!Number.isFinite(n)) return '-';
        const d = decimals === undefined ? 2 : decimals;
        return Number(n.toFixed(d)).toString();
    }

    function toSciParts(val) {
        const n = Number(val);
        if (!Number.isFinite(n) || n <= 0) return { mantissa: 0, exponent: 0 };
        let exp = Math.floor(Math.log10(n));
        let m = Math.round((n / Math.pow(10, exp)) * 100) / 100;
        if (m >= 10) {
            m = Math.round((m / 10) * 100) / 100;
            exp += 1;
        }
        return { mantissa: m, exponent: exp };
    }

    function fmtSci(val) {
        const n = Number(val);
        if (!Number.isFinite(n) || n <= 0) return '0';
        const p = toSciParts(n);
        return p.mantissa.toFixed(2).replace(/\.00$/, '').replace(/(\.\d)0$/, '$1') + ' × 10^' + p.exponent;
    }

    function fmtSciHtml(val) {
        const n = Number(val);
        if (!Number.isFinite(n) || n <= 0) return '0';
        const p = toSciParts(n);
        const mStr = p.mantissa.toFixed(2).replace(/\.00$/, '').replace(/(\.\d)0$/, '$1');
        return escHtml(mStr) + ' &times; 10<sup>' + escHtml(String(p.exponent)) + '</sup>';
    }

    function fmtTimestamp(ms) {
        const n = Number(ms);
        if (!Number.isFinite(n) || n <= 0) return '';
        try {
            const d = new Date(n);
            const pad = function (x) { return x < 10 ? '0' + x : String(x); };
            return pad(d.getDate()) + '.' + pad(d.getMonth() + 1) + '.' + d.getFullYear() + ' ' + pad(d.getHours()) + ':' + pad(d.getMinutes());
        } catch (_) {
            return '';
        }
    }

    function normSearch(s) {
        if (typeof window.normalizeSearchText === 'function') return window.normalizeSearchText(s);
        return String(s || '').toLowerCase().trim();
    }

    function hexToRgb(hex) {
        const clean = safeColor(hex, '#38BDF8').slice(1, 7);
        const num = parseInt(clean, 16);
        return { r: (num >> 16) & 255, g: (num >> 8) & 255, b: num & 255 };
    }

    function mixComponentsColor(components) {
        const list = Array.isArray(components) ? components : [];
        let total = 0;
        let r = 0;
        let g = 0;
        let b = 0;
        list.forEach(function (c) {
            const v = Math.max(0, parseNum(c && c.volume_ml, 0));
            if (v <= 0) return;
            const rgb = hexToRgb(c.color_hex);
            r += rgb.r * v;
            g += rgb.g * v;
            b += rgb.b * v;
            total += v;
        });
        if (total <= 1e-6) return { r: 79, g: 219, b: 200 };
        return {
            r: Math.round(r / total),
            g: Math.round(g / total),
            b: Math.round(b / total)
        };
    }

    function totalVolumeOf(erlen) {
        if (!erlen || !Array.isArray(erlen.components)) return 0;
        let sum = 0;
        erlen.components.forEach(function (c) {
            const v = parseNum(c && c.volume_ml, 0);
            if (v > 0) sum += v;
        });
        return Math.round(sum * 10000) / 10000;
    }

    function sortedPopHistory(erlen) {
        const raw = (erlen && Array.isArray(erlen.population_history)) ? erlen.population_history.slice() : [];
        raw.sort(function (a, b) {
            const ea = parseNum(a && a.elapsed_hours, 0);
            const eb = parseNum(b && b.elapsed_hours, 0);
            if (Math.abs(ea - eb) > 1e-6) return ea - eb;
            return parseNum(a && a.timestamp, 0) - parseNum(b && b.timestamp, 0);
        });
        return raw;
    }

    function normalizeToCfuClient(fmt, rawValue, mantissa, exponent, odFactor) {
        const f = String(fmt || 'OD600').toUpperCase();
        const k = (odFactor && odFactor > 0) ? odFactor : DEFAULT_OD_TO_CFU;
        const val = parseNum(rawValue, 0);
        if (f === 'OD600') return Math.max(0, val) * k;
        if (f === 'CFU_ML' || f === 'CELLS_ML') {
            const m = parseNum(mantissa, NaN);
            const e = parseNum(exponent, NaN);
            if (Number.isFinite(m) && Number.isFinite(e)) {
                return Math.max(0, m) * Math.pow(10, clamp(Math.round(e), -30, 30));
            }
            return Math.max(0, val);
        }
        if (f === 'LOG10_CFU') return Math.pow(10, clamp(val, -30, 30));
        if (f === 'MCFARLAND') return Math.max(0, val) * MCFARLAND_TO_CFU;
        if (f === 'DCW_GL') return Math.max(0, val) * DCW_TO_OD600 * k;
        return Math.max(0, val);
    }

    function computeKineticsClient(erlen) {
        const empty = { mu_per_hour: null, doubling_time_min: null, latest_cfu_ml: null, latest_od600: null, total_cells: null };
        if (!erlen) return empty;
        const sorted = sortedPopHistory(erlen);
        if (!sorted.length) return empty;
        const odFactor = parseNum(erlen.od_to_cfu_factor, DEFAULT_OD_TO_CFU) || DEFAULT_OD_TO_CFU;
        const last = sorted[sorted.length - 1];
        const latestCfu = parseNum(last.normalized_cfu_ml, 0);
        const latestOd = last.format === 'OD600'
            ? parseNum(last.raw_value, 0)
            : (odFactor > 0 ? latestCfu / odFactor : null);
        const vol = totalVolumeOf(erlen);
        const totalCells = latestCfu * vol;

        const measuredPos = sorted.filter(function (r) { return !r.is_estimated && parseNum(r.normalized_cfu_ml, 0) > 0; });
        const candidates = measuredPos.length >= 2
            ? measuredPos
            : sorted.filter(function (r) { return parseNum(r.normalized_cfu_ml, 0) > 0; });

        let mu = null;
        let tdMin = null;
        if (candidates.length >= 2) {
            const p2 = candidates[candidates.length - 1];
            for (let i = candidates.length - 2; i >= 0; i--) {
                const p1 = candidates[i];
                let dt = parseNum(p2.elapsed_hours, 0) - parseNum(p1.elapsed_hours, 0);
                if (dt <= 1e-6) {
                    dt = (parseNum(p2.timestamp, 0) - parseNum(p1.timestamp, 0)) / 3600000.0;
                }
                if (dt > 1e-6) {
                    const n1 = parseNum(p1.normalized_cfu_ml, 0);
                    const n2 = parseNum(p2.normalized_cfu_ml, 0);
                    if (n1 > 0 && n2 > 0) {
                        const muVal = Math.log(n2 / n1) / dt;
                        if (Number.isFinite(muVal)) {
                            mu = Math.round(muVal * 10000) / 10000;
                            if (muVal > 1e-6) {
                                const td = (Math.log(2) / muVal) * 60.0;
                                if (Number.isFinite(td)) tdMin = Math.round(td * 100) / 100;
                            }
                        }
                    }
                    break;
                }
            }
        }
        return {
            mu_per_hour: mu,
            doubling_time_min: tdMin,
            latest_cfu_ml: latestCfu,
            latest_od600: latestOd !== null ? Math.round(latestOd * 10000) / 10000 : null,
            total_cells: totalCells
        };
    }

    function getActivePid() {
        const cpd = window.currentProjectData;
        if (!cpd) return '';
        if (cpd.active_pid) return String(cpd.active_pid);
        if (cpd.active_project && cpd.active_project.id) return String(cpd.active_project.id);
        return '';
    }

    function getSelectedErlen() {
        if (!state.erlenler.length) return null;
        const found = state.erlenler.find(function (e) { return e && String(e.id) === String(state.selectedId); });
        return found || state.erlenler[0];
    }

    function isLightTheme() {
        try {
            const root = document.documentElement;
            if (root.classList.contains('light') || root.getAttribute('data-theme') === 'light') return true;
            if (document.body && document.body.classList.contains('light-theme')) return true;
            const bg = window.getComputedStyle(document.body).backgroundColor || '';
            const m = bg.match(/rgba?\((\d+),\s*(\d+),\s*(\d+)/);
            if (m) {
                const lum = (0.299 * Number(m[1]) + 0.587 * Number(m[2]) + 0.114 * Number(m[3]));
                return lum > 160;
            }
        } catch (_) {}
        return false;
    }

    function getCanvasPalette() {
        const light = isLightTheme();
        if (light) {
            return {
                bg: '#f8fafc',
                grid: 'rgba(15, 23, 42, 0.08)',
                axis: 'rgba(15, 23, 42, 0.35)',
                text: '#0f172a',
                muted: '#475569',
                glassStroke: 'rgba(15, 23, 42, 0.55)',
                glassFill: 'rgba(226, 232, 240, 0.35)',
                glassHighlight: 'rgba(255, 255, 255, 0.78)',
                tick: 'rgba(15, 23, 42, 0.42)',
                idealLine: '#0d9488',
                warnColor: '#d97706',
                dangerColor: '#dc2626',
                curveLine: '#0d9488',
                curveFillTop: 'rgba(13, 148, 136, 0.22)',
                curveFillBottom: 'rgba(13, 148, 136, 0.01)',
                eventLine: 'rgba(124, 58, 237, 0.55)',
                eventLabel: '#6d28d9'
            };
        }
        return {
            bg: '#080e1e',
            grid: 'rgba(79, 219, 200, 0.08)',
            axis: 'rgba(176, 184, 208, 0.35)',
            text: '#e2e8f8',
            muted: '#8d97b8',
            glassStroke: 'rgba(198, 224, 255, 0.65)',
            glassFill: 'rgba(18, 30, 58, 0.42)',
            glassHighlight: 'rgba(255, 255, 255, 0.26)',
            tick: 'rgba(226, 232, 248, 0.45)',
            idealLine: '#4fdbc8',
            warnColor: '#facc15',
            dangerColor: '#ff5451',
            curveLine: '#4fdbc8',
            curveFillTop: 'rgba(79, 219, 200, 0.28)',
            curveFillBottom: 'rgba(79, 219, 200, 0.01)',
            eventLine: 'rgba(168, 85, 247, 0.65)',
            eventLabel: '#c084fc'
        };
    }

    // ── Backend Köprüsü (QWebChannel) ────────────────────────────────────────

    function callSlot(methodName, args) {
        return new Promise(function (resolve, reject) {
            const backend = window.pyBackend || (typeof pyBackend !== 'undefined' ? pyBackend : null);
            if (!backend || typeof backend[methodName] !== 'function') {
                reject(new Error('Backend bağlantısı veya "' + methodName + '" slotu hazır değil.'));
                return;
            }
            let settled = false;
            const finish = function (raw) {
                if (settled) return;
                settled = true;
                try {
                    const parsed = typeof raw === 'string' ? JSON.parse(raw) : raw;
                    resolve(parsed);
                } catch (e) {
                    reject(new Error('Backend yanıtı ayrıştırılamadı.'));
                }
            };
            try {
                const ret = backend[methodName].apply(backend, (args || []).concat([finish]));
                if (ret && typeof ret.then === 'function') {
                    ret.then(finish, function (err) {
                        if (!settled) {
                            settled = true;
                            reject(err instanceof Error ? err : new Error(String(err || 'İşlem başarısız.')));
                        }
                    });
                }
            } catch (err) {
                if (!settled) {
                    settled = true;
                    reject(err instanceof Error ? err : new Error(String(err || 'Slot çağrı hatası.')));
                }
            }
        });
    }

    function fetchEnvanterSecenekleri(force) {
        const pid = getActivePid();
        if (!force && state.envanterLoadedPid === pid && state.envanter.length >= 0 && state.envanterLoadedPid !== null) {
            return Promise.resolve();
        }
        return callSlot('erlen_envanter_secenekleri', [pid]).then(function (res) {
            if (res && res.ok) {
                if (Array.isArray(res.hazir_besiyerleri) && res.hazir_besiyerleri.length) {
                    state.hazirBesiyerleri = res.hazir_besiyerleri;
                }
                state.envanter = Array.isArray(res.envanter) ? res.envanter : [];
                state.envanterLoadedPid = pid;
                if (isErlenTabVisible()) {
                    refreshSourcePickersDom();
                }
            }
        }).catch(function () {
            // Fallback hazır besiyerleri zaten mevcut
        });
    }

    function setBanner(type, text) {
        state.banner = text ? { type: type || 'info', text: String(text) } : null;
        renderBannerDom();
    }

    function renderBannerDom() {
        const el = document.getElementById('erlen-status-banner');
        if (!el) return;
        if (!state.banner || !state.banner.text) {
            el.classList.add('hidden');
            el.innerHTML = '';
            return;
        }
        const b = state.banner;
        const styles = b.type === 'error'
            ? 'bg-[rgba(255,84,81,0.12)] border-[#ff5451]/40 text-[#ffb4ab]'
            : (b.type === 'success'
                ? 'bg-[rgba(52,211,153,0.12)] border-[#34d399]/40 text-[#34d399]'
                : 'bg-[rgba(79,219,200,0.10)] border-[#4fdbc8]/35 text-[#4fdbc8]');
        el.className = 'rounded px-3 py-2 text-xs font-medium border flex items-center justify-between gap-2 ' + styles;
        el.innerHTML = '<span>' + escHtml(b.text) + '</span>'
            + '<button type="button" data-erlen-banner-close="1" class="opacity-80 hover:opacity-100 font-bold px-1" aria-label="Kapat">&times;</button>';
        const closeBtn = el.querySelector('button[data-erlen-banner-close]');
        if (closeBtn) {
            closeBtn.addEventListener('click', function () { setBanner(null, ''); });
        }
    }

    function syncDeneyEncodedAndBadge(erlenler) {
        state.erlenler = Array.isArray(erlenler) ? erlenler : [];
        if (typeof window.deneyDuzenekSayisiYaz === 'function') {
            window.deneyDuzenekSayisiYaz('erlenler', state.erlenler.length);
        }
        const encEl = document.getElementById('view-deney-encoded');
        if (encEl && encEl.value) {
            try {
                const data = JSON.parse(decodeURIComponent(encEl.value));
                if (!data.duzenekler || typeof data.duzenekler !== 'object') data.duzenekler = {};
                data.duzenekler.erlenler = state.erlenler;
                encEl.value = encodeURIComponent(JSON.stringify(data));
            } catch (_) {}
        }
    }

    function handleMutationResponse(res, successMsg, preferredId) {
        if (!res || res.ok !== true) {
            const msg = (res && (res.hata || res.error || res.message)) || 'İşlem gerçekleştirilemedi.';
            setBanner('error', msg);
            return false;
        }
        const list = Array.isArray(res.erlenler) ? res.erlenler : state.erlenler;
        syncDeneyEncodedAndBadge(list);
        if (preferredId) {
            state.selectedId = preferredId;
        } else if (res.erlen && res.erlen.id) {
            state.selectedId = res.erlen.id;
        } else if (!list.some(function (e) { return e && String(e.id) === String(state.selectedId); })) {
            state.selectedId = list.length ? list[0].id : null;
        }
        if (successMsg) setBanner('success', successMsg);
        renderErlenPanel();
        return true;
    }

    function isErlenTabVisible() {
        const modal = document.getElementById('deney-view-modal');
        const duzTab = document.getElementById('deney-tab-duzenek');
        const erlenTab = document.getElementById('duz-tab-erlenler');
        if (!modal || modal.classList.contains('hidden')) return false;
        if (!duzTab || duzTab.classList.contains('hidden')) return false;
        if (!erlenTab || erlenTab.classList.contains('hidden')) return false;
        return true;
    }

    // ── 3 Kaynaklı Besiyeri Seçici (Hazır / Özel Düz Metin / Envanterden Seç) ─

    function resolveMediaSource(key) {
        const src = state.sources[key];
        if (!src) return { media_name: 'LB Broth', color_hex: '#EAB308', inventory_id: null };
        if (src.mode === 'preset') {
            const list = state.hazirBesiyerleri.length ? state.hazirBesiyerleri : FALLBACK_PRESETS;
            const item = list[clamp(src.presetIdx || 0, 0, list.length - 1)] || list[0];
            return {
                media_name: item.name,
                color_hex: safeColor(item.color_hex, '#EAB308'),
                inventory_id: null
            };
        }
        if (src.mode === 'custom') {
            return {
                media_name: String(src.customName || '').trim(),
                color_hex: safeColor(src.customColor, '#38BDF8'),
                inventory_id: null
            };
        }
        // mode === 'inventory'
        const inv = state.envanter.find(function (x) { return String(x.eid) === String(src.invId); });
        return {
            media_name: inv ? String(inv.ad || '').trim() : '',
            color_hex: safeColor(src.invColor, '#4FDBC8'),
            inventory_id: inv ? String(inv.eid) : null
        };
    }

    function buildSourcePickerHtml(key, title) {
        const src = state.sources[key];
        const presets = state.hazirBesiyerleri.length ? state.hazirBesiyerleri : FALLBACK_PRESETS;
        const filterNorm = normSearch(src.invFilter || '');
        const filteredEnv = state.envanter.filter(function (item) {
            if (!filterNorm) return true;
            const hay = normSearch([item.ad, item.lokasyon, item.lot, item.kapsam, item.birim].join(' '));
            return hay.indexOf(filterNorm) !== -1;
        });
        if (src.mode === 'inventory' && !src.invId && filteredEnv.length) {
            src.invId = String(filteredEnv[0].eid);
        }
        const selectedInv = state.envanter.find(function (x) { return String(x.eid) === String(src.invId); });

        const tabBtn = function (modeId, label, icon) {
            const active = src.mode === modeId;
            return '<button type="button" data-src-key="' + escHtml(key) + '" data-src-mode="' + escHtml(modeId) + '" '
                + 'class="px-2.5 py-1 rounded text-[11px] font-bold flex items-center gap-1 transition-colors border '
                + (active
                    ? 'bg-[rgba(79,219,200,0.16)] text-[#4fdbc8] border-[#4fdbc8]/50'
                    : 'bg-[#0c1228] text-[#6b7394] border-[#1e2d4a] hover:text-[#e2e8f8]')
                + '"><span class="material-symbols-outlined text-[14px]">' + icon + '</span>' + escHtml(label) + '</button>';
        };

        let bodyHtml = '';
        if (src.mode === 'preset') {
            const opts = presets.map(function (p, idx) {
                return '<option value="' + idx + '"' + (idx === src.presetIdx ? ' selected' : '') + '>'
                    + escHtml(p.name) + (p.category === 'SUPPLEMENT' ? ' (Takviye)' : '') + '</option>';
            }).join('');
            const cur = presets[clamp(src.presetIdx || 0, 0, presets.length - 1)] || presets[0];
            bodyHtml = '<div class="flex items-center gap-2">'
                + '<span class="w-4 h-4 rounded-full shrink-0 border border-white/20" style="background:' + safeColor(cur.color_hex, '#EAB308') + '"></span>'
                + '<select data-src-preset="' + escHtml(key) + '" class="flex-1 bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
                + opts + '</select></div>';
        } else if (src.mode === 'custom') {
            const swatches = COLOR_SWATCHES.map(function (c) {
                const sel = c.toUpperCase() === safeColor(src.customColor, '#38BDF8').toUpperCase();
                return '<button type="button" data-src-swatch="' + escHtml(key) + '" data-swatch-color="' + c + '" '
                    + 'class="w-4 h-4 rounded-full border ' + (sel ? 'border-white scale-110' : 'border-white/20 opacity-80 hover:opacity-100') + '" '
                    + 'style="background:' + c + '" title="' + c + '"></button>';
            }).join('');
            bodyHtml = '<div class="flex flex-col gap-2">'
                + '<div class="flex items-center gap-2">'
                +   '<input type="text" data-src-custom-name="' + escHtml(key) + '" value="' + escHtml(src.customName || '') + '" '
                +     'placeholder="Özel besiyeri / çözelti adı yazın (örn: LB + Ampisilin 100 µg/mL)" '
                +     'class="flex-1 bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
                +   '<input type="color" data-src-custom-color="' + escHtml(key) + '" value="' + safeColor(src.customColor, '#38BDF8').slice(0, 7) + '" '
                +     'class="w-8 h-7 rounded bg-transparent border border-[#1e2d4a] cursor-pointer shrink-0" title="Sıvı Rengi">'
                + '</div>'
                + '<div class="flex items-center gap-1.5 flex-wrap">' + swatches + '</div>'
                + '</div>';
        } else {
            const invOpts = filteredEnv.length
                ? filteredEnv.map(function (item) {
                    const extra = [
                        item.miktar !== undefined && item.miktar !== '' ? (item.miktar + ' ' + (item.birim || '')) : '',
                        item.lokasyon ? item.lokasyon : '',
                        item.lot ? ('Lot: ' + item.lot) : ''
                    ].filter(Boolean).join(' • ');
                    const sel = String(item.eid) === String(src.invId) ? ' selected' : '';
                    return '<option value="' + escHtml(item.eid) + '"' + sel + '>'
                        + escHtml(item.ad) + (extra ? ' — ' + escHtml(extra) : '') + '</option>';
                }).join('')
                : '<option value="">Eşleşen envanter kaydı bulunamadı</option>';
            bodyHtml = '<div class="flex flex-col gap-2">'
                + '<div class="flex items-center gap-2">'
                +   '<input type="text" data-src-inv-filter="' + escHtml(key) + '" value="' + escHtml(src.invFilter || '') + '" '
                +     'placeholder="Envanterde ara (ad, lokasyon, lot)..." '
                +     'class="flex-1 bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
                +   '<input type="color" data-src-inv-color="' + escHtml(key) + '" value="' + safeColor(src.invColor, '#4FDBC8').slice(0, 7) + '" '
                +     'class="w-8 h-7 rounded bg-transparent border border-[#1e2d4a] cursor-pointer shrink-0" title="Sıvı Rengi">'
                + '</div>'
                + '<select data-src-inv-select="' + escHtml(key) + '" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
                + invOpts + '</select>'
                + (selectedInv
                    ? '<div class="text-[11px] text-[#4fdbc8] bg-[rgba(79,219,200,0.08)] border border-[#4fdbc8]/25 rounded px-2 py-1 flex flex-wrap items-center gap-2">'
                        + '<span class="font-bold">Seçili: ' + escHtml(selectedInv.ad) + '</span>'
                        + (selectedInv.miktar !== undefined ? '<span class="text-[#b0b8d0]">Stok: ' + escHtml(String(selectedInv.miktar)) + ' ' + escHtml(selectedInv.birim || '') + '</span>' : '')
                        + (selectedInv.lokasyon ? '<span class="text-[#6b7394]">' + escHtml(selectedInv.lokasyon) + '</span>' : '')
                        + (selectedInv.skt ? '<span class="text-[#6b7394]">SKT: ' + escHtml(selectedInv.skt) + '</span>' : '')
                      + '</div>'
                    : '<div class="text-[11px] text-[#6b7394]">Proje veya genel lab envanterinden bir kayıt seçin.</div>')
                + '</div>';
        }

        return '<div class="rounded border border-[#1e2d4a] bg-[#080e1e]/60 p-2.5 flex flex-col gap-2" data-src-box="' + escHtml(key) + '">'
            + '<div class="flex flex-wrap items-center justify-between gap-2">'
            +   '<span class="text-[10px] font-bold uppercase tracking-wider text-[#6b7394]">' + escHtml(title || 'Besiyeri Kaynağı') + '</span>'
            +   '<div class="flex items-center gap-1 flex-wrap">'
            +     tabBtn('preset', 'Hazır', 'science')
            +     tabBtn('custom', 'Özel Metin', 'edit_note')
            +     tabBtn('inventory', 'Envanter (' + state.envanter.length + ')', 'inventory_2')
            +   '</div>'
            + '</div>'
            + bodyHtml
            + '</div>';
    }

    function bindSourcePickerEvents(rootEl, onChangeCb) {
        if (!rootEl) return;
        rootEl.querySelectorAll('button[data-src-mode]').forEach(function (btn) {
            btn.addEventListener('click', function () {
                const key = btn.getAttribute('data-src-key');
                const mode = btn.getAttribute('data-src-mode');
                if (!state.sources[key]) return;
                state.sources[key].mode = mode;
                if (mode === 'inventory') fetchEnvanterSecenekleri(false);
                refreshSingleSourcePicker(key, onChangeCb);
                if (onChangeCb) onChangeCb(key);
            });
        });
        rootEl.querySelectorAll('select[data-src-preset]').forEach(function (sel) {
            sel.addEventListener('change', function () {
                const key = sel.getAttribute('data-src-preset');
                if (!state.sources[key]) return;
                state.sources[key].presetIdx = Number(sel.value) || 0;
                refreshSingleSourcePicker(key, onChangeCb);
                if (onChangeCb) onChangeCb(key);
            });
        });
        rootEl.querySelectorAll('input[data-src-custom-name]').forEach(function (inp) {
            inp.addEventListener('input', function () {
                const key = inp.getAttribute('data-src-custom-name');
                if (!state.sources[key]) return;
                state.sources[key].customName = inp.value;
                if (onChangeCb) onChangeCb(key);
            });
        });
        rootEl.querySelectorAll('input[data-src-custom-color]').forEach(function (inp) {
            inp.addEventListener('input', function () {
                const key = inp.getAttribute('data-src-custom-color');
                if (!state.sources[key]) return;
                state.sources[key].customColor = inp.value;
                if (onChangeCb) onChangeCb(key);
            });
        });
        rootEl.querySelectorAll('button[data-src-swatch]').forEach(function (btn) {
            btn.addEventListener('click', function () {
                const key = btn.getAttribute('data-src-swatch');
                const col = btn.getAttribute('data-swatch-color');
                if (!state.sources[key]) return;
                state.sources[key].customColor = col;
                refreshSingleSourcePicker(key, onChangeCb);
                if (onChangeCb) onChangeCb(key);
            });
        });
        rootEl.querySelectorAll('input[data-src-inv-filter]').forEach(function (inp) {
            inp.addEventListener('input', function () {
                const key = inp.getAttribute('data-src-inv-filter');
                if (!state.sources[key]) return;
                const pos = inp.selectionStart;
                state.sources[key].invFilter = inp.value;
                refreshSingleSourcePicker(key, onChangeCb);
                const newInp = document.querySelector('input[data-src-inv-filter="' + key + '"]');
                if (newInp) {
                    newInp.focus();
                    try { newInp.setSelectionRange(pos, pos); } catch (_) {}
                }
                if (onChangeCb) onChangeCb(key);
            });
        });
        rootEl.querySelectorAll('select[data-src-inv-select]').forEach(function (sel) {
            sel.addEventListener('change', function () {
                const key = sel.getAttribute('data-src-inv-select');
                if (!state.sources[key]) return;
                state.sources[key].invId = sel.value;
                refreshSingleSourcePicker(key, onChangeCb);
                if (onChangeCb) onChangeCb(key);
            });
        });
        rootEl.querySelectorAll('input[data-src-inv-color]').forEach(function (inp) {
            inp.addEventListener('input', function () {
                const key = inp.getAttribute('data-src-inv-color');
                if (!state.sources[key]) return;
                state.sources[key].invColor = inp.value;
                if (onChangeCb) onChangeCb(key);
            });
        });
    }

    function refreshSingleSourcePicker(key, onChangeCb) {
        const box = document.querySelector('[data-src-box="' + key + '"]');
        if (!box || !box.parentElement) return;
        const titleEl = box.querySelector('span');
        const title = titleEl ? titleEl.textContent : 'Besiyeri Kaynağı';
        const wrapper = document.createElement('div');
        wrapper.innerHTML = buildSourcePickerHtml(key, title);
        const nextBox = wrapper.firstElementChild;
        if (nextBox) {
            box.replaceWith(nextBox);
            bindSourcePickerEvents(nextBox, onChangeCb || onAnySourceChanged);
        }
    }

    function refreshSourcePickersDom() {
        ['create', 'replenish', 'add'].forEach(function (k) {
            refreshSingleSourcePicker(k, onAnySourceChanged);
        });
    }

    function onAnySourceChanged(key) {
        if (key === 'replenish') updateWithdrawPreview();
        if (key === 'add') updateAddPreview();
    }

    // ── Analitik Frustum (Kesik Koni) Hacim -> Yükseklik & Erlen Canvas ──────

    function frustumHeightRatio(fillFraction, bottomR, topR) {
        const f = clamp(fillFraction, 0, 1);
        if (f <= 0) return 0;
        if (f >= 1) return 1;
        const diff = bottomR - topR;
        if (Math.abs(diff) < 1e-6) return f;
        const R3 = bottomR * bottomR * bottomR;
        const r3 = topR * topR * topR;
        const targetR = Math.cbrt(Math.max(0, R3 - f * (R3 - r3)));
        return clamp((bottomR - targetR) / diff, 0, 1);
    }

    function ensureParticles(count) {
        const arr = state.anim.particles;
        while (arr.length < count) {
            arr.push({
                u: Math.random(),       // dikey 0..1 (sıvı içinde)
                xNorm: (Math.random() * 2 - 1) * 0.85,
                size: 1.0 + Math.random() * 1.9,
                speed: 0.4 + Math.random() * 1.1,
                phase: Math.random() * Math.PI * 2
            });
        }
        if (arr.length > count) arr.length = count;
    }

    function drawErlenCanvas(canvas, erlen, dtSec) {
        if (!canvas || !erlen) return;
        const rect = canvas.getBoundingClientRect();
        const cssW = Math.max(180, Math.round(rect.width || 240));
        const cssH = Math.max(210, Math.round(rect.height || 260));
        const dpr = window.devicePixelRatio || 1;
        if (canvas.width !== Math.round(cssW * dpr) || canvas.height !== Math.round(cssH * dpr)) {
            canvas.width = Math.round(cssW * dpr);
            canvas.height = Math.round(cssH * dpr);
        }
        const ctx = canvas.getContext('2d');
        if (!ctx) return;
        ctx.save();
        ctx.scale(dpr, dpr);
        ctx.clearRect(0, 0, cssW, cssH);

        const pal = getCanvasPalette();
        const cap = Math.max(1, parseNum(erlen.capacity_ml, 250));
        const vol = totalVolumeOf(erlen);
        const targetFill = clamp(vol / cap, 0, 1);
        const targetRgb = mixComponentsColor(erlen.components);
        const rpm = Math.max(0, parseNum(erlen.shaking_rpm, 0));
        const kin = computeKineticsClient(erlen);
        const od600 = kin.latest_od600 !== null ? Math.max(0, kin.latest_od600) : 0;

        if (state.anim.flaskId !== erlen.id) {
            state.anim.flaskId = erlen.id;
            state.anim.displayedFill = targetFill;
            state.anim.displayedColor = { r: targetRgb.r, g: targetRgb.g, b: targetRgb.b };
        } else {
            const lerp = Math.min(1, dtSec * 8.5);
            state.anim.displayedFill += (targetFill - state.anim.displayedFill) * lerp;
            state.anim.displayedColor.r += (targetRgb.r - state.anim.displayedColor.r) * lerp;
            state.anim.displayedColor.g += (targetRgb.g - state.anim.displayedColor.g) * lerp;
            state.anim.displayedColor.b += (targetRgb.b - state.anim.displayedColor.b) * lerp;
        }

        const reducedMotion = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
        if (!reducedMotion && rpm > 0) {
            state.anim.phase += dtSec * (1.6 + (rpm / 120) * 3.4);
        }

        // Geometri (konik gövde + boyun + dudak)
        const cx = cssW * 0.48;
        const neckTopY = 22;
        const neckBottomY = 66;
        const baseY = cssH - 22;
        const coneH = baseY - neckBottomY;
        const neckR = Math.min(cssW * 0.105, 22);
        const baseR = Math.min(cssW * 0.36, 86);
        const cornerR = 14;

        // Taban gölgesi
        ctx.save();
        const shadowGrad = ctx.createRadialGradient(cx, baseY + 5, 4, cx, baseY + 5, baseR * 0.98);
        shadowGrad.addColorStop(0, 'rgba(0,0,0,0.38)');
        shadowGrad.addColorStop(1, 'rgba(0,0,0,0)');
        ctx.fillStyle = shadowGrad;
        ctx.beginPath();
        ctx.ellipse(cx, baseY + 5, baseR * 0.96, 8, 0, 0, Math.PI * 2);
        ctx.fill();
        ctx.restore();

        // Erlen iç kontur path fonksiyonu
        function buildFlaskPath(inset) {
            const ins = inset || 0;
            const nR = Math.max(6, neckR - ins);
            const bR = Math.max(14, baseR - ins);
            const cR = Math.max(4, cornerR - ins * 0.5);
            const topY = neckTopY + ins;
            const botY = baseY - ins;
            ctx.beginPath();
            ctx.moveTo(cx - nR, topY);
            ctx.lineTo(cx - nR, neckBottomY);
            ctx.lineTo(cx - bR, botY - cR);
            ctx.quadraticCurveTo(cx - bR, botY, cx - bR + cR, botY);
            ctx.lineTo(cx + bR - cR, botY);
            ctx.quadraticCurveTo(cx + bR, botY, cx + bR, botY - cR);
            ctx.lineTo(cx + nR, neckBottomY);
            ctx.lineTo(cx + nR, topY);
            ctx.closePath();
        }

        // Cam arka dolgu
        buildFlaskPath(0);
        ctx.fillStyle = pal.glassFill;
        ctx.fill();

        // Sıvı çizimi (frustum cbrt yükseklik)
        const fill = clamp(state.anim.displayedFill, 0, 1);
        if (fill > 0.002) {
            const u = frustumHeightRatio(fill, baseR, neckR);
            const surfaceY = baseY - u * coneH;
            const curHalfW = baseR - (baseR - neckR) * u;
            const amp = reducedMotion || rpm <= 0 ? 0 : Math.min(7.5, 1.1 + (rpm / 65) * 1.45) * (0.45 + 0.55 * (1 - u * 0.45));
            const phase = state.anim.phase;

            const r = Math.round(state.anim.displayedColor.r);
            const g = Math.round(state.anim.displayedColor.g);
            const b = Math.round(state.anim.displayedColor.b);
            const turbidity = clamp(od600 / 2.2, 0, 1);
            const alphaTop = 0.56 + turbidity * 0.34;
            const alphaBot = 0.80 + turbidity * 0.18;

            ctx.save();
            buildFlaskPath(2.2);
            ctx.clip();

            // Arka dalga katmanı (derinlik)
            ctx.beginPath();
            ctx.moveTo(cx - baseR - 10, baseY + 6);
            const steps = 36;
            for (let i = 0; i <= steps; i++) {
                const t = i / steps;
                const x = (cx - curHalfW - 8) + t * ((curHalfW + 8) * 2);
                const wave = Math.sin(t * Math.PI * 2.1 - phase * 0.85) * amp * 0.6;
                ctx.lineTo(x, surfaceY + wave - 1.5);
            }
            ctx.lineTo(cx + baseR + 10, baseY + 6);
            ctx.closePath();
            ctx.fillStyle = 'rgba(' + Math.max(0, r - 25) + ',' + Math.max(0, g - 25) + ',' + Math.max(0, b - 25) + ',' + (alphaTop * 0.55).toFixed(3) + ')';
            ctx.fill();

            // Ana sıvı gövdesi
            ctx.beginPath();
            ctx.moveTo(cx - baseR - 10, baseY + 6);
            for (let i = 0; i <= steps; i++) {
                const t = i / steps;
                const x = (cx - curHalfW - 8) + t * ((curHalfW + 8) * 2);
                const centerDip = rpm > 120 ? Math.sin(t * Math.PI) * Math.min(3.2, (rpm - 120) / 90) : 0;
                const w1 = Math.sin(t * Math.PI * 2.2 + phase) * amp;
                const w2 = Math.cos(t * Math.PI * 4.1 - phase * 1.35) * amp * 0.32;
                ctx.lineTo(x, surfaceY + w1 + w2 + centerDip);
            }
            ctx.lineTo(cx + baseR + 10, baseY + 6);
            ctx.closePath();
            const liqGrad = ctx.createLinearGradient(cx, surfaceY - 4, cx, baseY);
            liqGrad.addColorStop(0, 'rgba(' + r + ',' + g + ',' + b + ',' + alphaTop.toFixed(3) + ')');
            liqGrad.addColorStop(1, 'rgba(' + Math.max(0, r - 28) + ',' + Math.max(0, g - 28) + ',' + Math.max(0, b - 28) + ',' + alphaBot.toFixed(3) + ')');
            ctx.fillStyle = liqGrad;
            ctx.fill();

            // OD600 bulanıklık sisi
            if (turbidity > 0.04) {
                const hazeGrad = ctx.createLinearGradient(cx, surfaceY, cx, baseY);
                hazeGrad.addColorStop(0, 'rgba(255,255,255,' + (turbidity * 0.14).toFixed(3) + ')');
                hazeGrad.addColorStop(1, 'rgba(248,250,252,' + (turbidity * 0.28).toFixed(3) + ')');
                ctx.fillStyle = hazeGrad;
                ctx.fillRect(cx - baseR, surfaceY - amp - 4, baseR * 2, baseY - surfaceY + amp + 10);
            }

            // OD600 parçacık (hücre süspansiyonu) animasyonu
            const particleCount = od600 > 0.01 ? Math.round(clamp(10 + od600 * 32, 10, 72)) : (rpm > 0 ? 6 : 0);
            if (particleCount > 0) {
                ensureParticles(particleCount);
                const liqH = Math.max(4, baseY - surfaceY);
                ctx.fillStyle = od600 > 0.01
                    ? 'rgba(255, 255, 255, ' + clamp(0.18 + turbidity * 0.45, 0.18, 0.65).toFixed(2) + ')'
                    : 'rgba(255, 255, 255, 0.18)';
                for (let i = 0; i < state.anim.particles.length; i++) {
                    const p = state.anim.particles[i];
                    const py = surfaceY + 4 + p.u * Math.max(2, liqH - 8);
                    const uLocal = clamp((baseY - py) / coneH, 0, 1);
                    const hwLocal = (baseR - (baseR - neckR) * uLocal) * 0.86;
                    const orbit = reducedMotion ? 0 : Math.sin(phase * p.speed + p.phase) * (rpm > 0 ? 0.35 : 0.04);
                    const px = cx + clamp(p.xNorm + orbit, -0.92, 0.92) * hwLocal;
                    ctx.beginPath();
                    ctx.arc(px, py, p.size, 0, Math.PI * 2);
                    ctx.fill();
                }
            }

            // Menisküs yüzey parlama çizgisi
            ctx.beginPath();
            for (let i = 0; i <= steps; i++) {
                const t = i / steps;
                const x = (cx - curHalfW - 4) + t * ((curHalfW + 4) * 2);
                const centerDip = rpm > 120 ? Math.sin(t * Math.PI) * Math.min(3.2, (rpm - 120) / 90) : 0;
                const w1 = Math.sin(t * Math.PI * 2.2 + phase) * amp;
                const w2 = Math.cos(t * Math.PI * 4.1 - phase * 1.35) * amp * 0.32;
                const y = surfaceY + w1 + w2 + centerDip;
                if (i === 0) ctx.moveTo(x, y);
                else ctx.lineTo(x, y);
            }
            ctx.strokeStyle = 'rgba(255, 255, 255, 0.55)';
            ctx.lineWidth = 1.6;
            ctx.stroke();

            ctx.restore();
        }

        // %40 İdeal Çalışma Hacmi Kesikli Rehber Çizgisi
        const uIdeal = frustumHeightRatio(0.40, baseR, neckR);
        const yIdeal = baseY - uIdeal * coneH;
        const hwIdeal = baseR - (baseR - neckR) * uIdeal;
        ctx.save();
        ctx.setLineDash([4, 3]);
        ctx.strokeStyle = pal.idealLine;
        ctx.lineWidth = 1.25;
        ctx.beginPath();
        ctx.moveTo(cx - hwIdeal + 4, yIdeal);
        ctx.lineTo(cx + hwIdeal + 8, yIdeal);
        ctx.stroke();
        ctx.setLineDash([]);
        ctx.font = 'bold 9.5px Inter, sans-serif';
        ctx.fillStyle = pal.idealLine;
        ctx.textAlign = 'left';
        ctx.fillText('%40 İdeal', cx + hwIdeal + 10, yIdeal + 3);
        ctx.restore();

        // Mezür çizgileri (%20, %40, %60, %80, %100)
        ctx.save();
        ctx.font = '9px Inter, sans-serif';
        ctx.textAlign = 'left';
        [0.2, 0.4, 0.6, 0.8, 1.0].forEach(function (frac) {
            const uTick = frustumHeightRatio(frac, baseR, neckR);
            const yTick = baseY - uTick * coneH;
            const hwTick = baseR - (baseR - neckR) * uTick;
            ctx.strokeStyle = pal.tick;
            ctx.lineWidth = frac === 0.4 ? 1.4 : 1;
            ctx.beginPath();
            ctx.moveTo(cx + hwTick - 11, yTick);
            ctx.lineTo(cx + hwTick - 2, yTick);
            ctx.stroke();
            if (frac !== 0.4) {
                ctx.fillStyle = pal.muted;
                ctx.fillText(Math.round(cap * frac) + ' mL', cx + hwTick + 6, yTick + 3);
            }
        });
        ctx.restore();

        // Cam dış konturu
        buildFlaskPath(0);
        ctx.strokeStyle = pal.glassStroke;
        ctx.lineWidth = 2.2;
        ctx.stroke();

        // Boyun dudak halkası (rim)
        ctx.save();
        ctx.beginPath();
        ctx.roundRect ? ctx.roundRect(cx - neckR - 4, neckTopY - 4, (neckR + 4) * 2, 7, 3.5) : ctx.rect(cx - neckR - 4, neckTopY - 4, (neckR + 4) * 2, 7);
        ctx.fillStyle = pal.glassFill;
        ctx.fill();
        ctx.strokeStyle = pal.glassStroke;
        ctx.lineWidth = 1.8;
        ctx.stroke();
        ctx.restore();

        // Sol cam speküler parlama şeridi
        ctx.save();
        ctx.beginPath();
        ctx.moveTo(cx - neckR + 5, neckTopY + 8);
        ctx.lineTo(cx - neckR + 5, neckBottomY + 2);
        ctx.lineTo(cx - baseR + 14, baseY - 18);
        ctx.strokeStyle = pal.glassHighlight;
        ctx.lineWidth = 2.6;
        ctx.lineCap = 'round';
        ctx.stroke();
        ctx.restore();

        // Üst sol doluluk / RPM etiketi
        ctx.save();
        ctx.font = 'bold 11px Inter, sans-serif';
        ctx.fillStyle = fill > 0.45 ? pal.warnColor : pal.text;
        ctx.textAlign = 'left';
        ctx.fillText(fmtNum(vol, 1) + ' / ' + fmtNum(cap, 0) + ' mL', 8, 16);
        ctx.font = '10px Inter, sans-serif';
        ctx.fillStyle = pal.muted;
        ctx.fillText('%' + fmtNum(fill * 100, 1) + ' doluluk', 8, 30);
        if (rpm > 0) {
            ctx.fillStyle = pal.idealLine;
            ctx.fillText(rpm + ' RPM', 8, 44);
        }
        ctx.restore();

        ctx.restore();
    }

    function startFlaskAnimation() {
        stopFlaskAnimation();
        state.anim.lastTs = performance.now();
        const step = function (now) {
            if (!isErlenTabVisible()) {
                state.anim.rafId = null;
                return;
            }
            const canvas = document.getElementById('erlen-flask-canvas');
            const erlen = getSelectedErlen();
            if (!canvas || !erlen) {
                state.anim.rafId = null;
                return;
            }
            const dtSec = Math.min(0.05, Math.max(0.001, (now - state.anim.lastTs) / 1000));
            state.anim.lastTs = now;
            drawErlenCanvas(canvas, erlen, dtSec);
            state.anim.rafId = window.requestAnimationFrame(step);
        };
        state.anim.rafId = window.requestAnimationFrame(step);
    }

    function stopFlaskAnimation() {
        if (state.anim.rafId !== null) {
            window.cancelAnimationFrame(state.anim.rafId);
            state.anim.rafId = null;
        }
    }

    // ── İnteraktif Büyüme Eğrisi <canvas> ────────────────────────────────────

    function drawGrowthCurveCanvas(canvas, erlen) {
        if (!canvas || !erlen) return;
        const rect = canvas.getBoundingClientRect();
        const cssW = Math.max(260, Math.round(rect.width || 560));
        const cssH = Math.max(200, Math.round(rect.height || 230));
        const dpr = window.devicePixelRatio || 1;
        if (canvas.width !== Math.round(cssW * dpr) || canvas.height !== Math.round(cssH * dpr)) {
            canvas.width = Math.round(cssW * dpr);
            canvas.height = Math.round(cssH * dpr);
        }
        const ctx = canvas.getContext('2d');
        if (!ctx) return;
        ctx.save();
        ctx.scale(dpr, dpr);
        ctx.clearRect(0, 0, cssW, cssH);

        const pal = getCanvasPalette();
        const padL = 54;
        const padR = 20;
        const padT = 26;
        const padB = 34;
        const plotW = Math.max(60, cssW - padL - padR);
        const plotH = Math.max(60, cssH - padT - padB);

        const odFactor = parseNum(erlen.od_to_cfu_factor, DEFAULT_OD_TO_CFU) || DEFAULT_OD_TO_CFU;
        const mode = state.chartAxisMode; // 'LOG10' | 'OD600'
        const popList = sortedPopHistory(erlen);
        const mediaEvents = (Array.isArray(erlen.media_history) ? erlen.media_history : []).filter(function (ev) {
            return ev && ev.event_type !== 'INITIAL_FILL' && (ev.delta_add_ml > 0 || (ev.dilution_ratio && ev.dilution_ratio < 0.999));
        });

        const points = popList.map(function (rec) {
            const cfu = Math.max(0, parseNum(rec.normalized_cfu_ml, 0));
            const od = rec.format === 'OD600' ? Math.max(0, parseNum(rec.raw_value, 0)) : (cfu / odFactor);
            const yVal = mode === 'OD600'
                ? od
                : (cfu > 0 ? Math.log10(cfu) : 0);
            return {
                rec: rec,
                x: Math.max(0, parseNum(rec.elapsed_hours, 0)),
                y: Number.isFinite(yVal) ? yVal : 0,
                cfu: cfu,
                od: od
            };
        });

        // Boş veri durumu
        if (!points.length) {
            ctx.fillStyle = pal.muted;
            ctx.font = '12px Inter, sans-serif';
            ctx.textAlign = 'center';
            ctx.fillText('Büyüme eğrisi için henüz popülasyon ölçümü girilmedi.', cssW / 2, cssH / 2);
            state.chartPoints = [];
            ctx.restore();
            return;
        }

        const allX = points.map(function (p) { return p.x; }).concat(mediaEvents.map(function (e) { return Math.max(0, parseNum(e.elapsed_hours, 0)); }));
        const maxXRaw = Math.max.apply(null, allX.concat([1]));
        const minX = 0;
        const maxX = maxXRaw <= 0 ? 1 : maxXRaw * 1.08;

        const allY = points.map(function (p) { return p.y; });
        let minY = Math.min.apply(null, allY);
        let maxY = Math.max.apply(null, allY);
        if (mode === 'OD600') {
            minY = 0;
            maxY = Math.max(0.5, maxY * 1.18);
        } else {
            if (Math.abs(maxY - minY) < 0.8) {
                minY = Math.max(0, minY - 0.8);
                maxY = maxY + 0.8;
            } else {
                const span = maxY - minY;
                minY = Math.max(0, minY - span * 0.14);
                maxY = maxY + span * 0.14;
            }
        }

        const toPxX = function (x) { return padL + ((x - minX) / (maxX - minX || 1)) * plotW; };
        const toPxY = function (y) { return padT + plotH - ((y - minY) / (maxY - minY || 1)) * plotH; };

        // Yatay ızgara ve Y etiketleri
        ctx.strokeStyle = pal.grid;
        ctx.lineWidth = 1;
        ctx.font = '10px Inter, sans-serif';
        ctx.fillStyle = pal.muted;
        const yTicks = 4;
        for (let i = 0; i <= yTicks; i++) {
            const frac = i / yTicks;
            const yVal = minY + frac * (maxY - minY);
            const py = toPxY(yVal);
            ctx.beginPath();
            ctx.moveTo(padL, py);
            ctx.lineTo(padL + plotW, py);
            ctx.stroke();
            ctx.textAlign = 'right';
            ctx.fillText(fmtNum(yVal, mode === 'OD600' ? 2 : 1), padL - 7, py + 3);
        }

        // X ekseni etiketleri
        const xTicks = 5;
        for (let i = 0; i <= xTicks; i++) {
            const xVal = minX + (i / xTicks) * (maxX - minX);
            const px = toPxX(xVal);
            ctx.beginPath();
            ctx.moveTo(px, padT);
            ctx.lineTo(px, padT + plotH);
            ctx.stroke();
            ctx.textAlign = 'center';
            ctx.fillText(fmtNum(xVal, 1) + ' s', px, padT + plotH + 16);
        }

        // Eksen çizgileri ve başlıklar
        ctx.strokeStyle = pal.axis;
        ctx.lineWidth = 1.2;
        ctx.beginPath();
        ctx.moveTo(padL, padT);
        ctx.lineTo(padL, padT + plotH);
        ctx.lineTo(padL + plotW, padT + plotH);
        ctx.stroke();

        ctx.fillStyle = pal.muted;
        ctx.font = 'bold 10px Inter, sans-serif';
        ctx.textAlign = 'left';
        ctx.fillText(mode === 'OD600' ? 'OD600' : 'Log10 (CFU/mL)', padL, 14);
        ctx.textAlign = 'right';
        ctx.fillText('Geçen Süre (saat)', padL + plotW, cssH - 4);

        // Ortam yenileme / seyrelme dikey olay çizgileri
        mediaEvents.forEach(function (ev) {
            const ex = Math.max(0, parseNum(ev.elapsed_hours, 0));
            const px = toPxX(ex);
            ctx.save();
            ctx.setLineDash([4, 3]);
            ctx.strokeStyle = pal.eventLine;
            ctx.lineWidth = 1.2;
            ctx.beginPath();
            ctx.moveTo(px, padT);
            ctx.lineTo(px, padT + plotH);
            ctx.stroke();
            ctx.setLineDash([]);
            ctx.fillStyle = pal.eventLabel;
            ctx.font = 'bold 9px Inter, sans-serif';
            ctx.textAlign = 'center';
            const tag = ev.event_type === 'AUTO_REPLENISH' ? 'Yenileme' : (ev.event_type === 'TOP_UP' ? 'Tamamlama' : '+Besiyeri');
            ctx.fillText(tag, clamp(px, padL + 24, padL + plotW - 24), padT - 6);
            ctx.restore();
        });

        // Alan gradyanı + çizgi
        const mapped = points.map(function (p) {
            return { px: toPxX(p.x), py: toPxY(p.y), data: p };
        });
        state.chartPoints = mapped;

        if (mapped.length >= 2) {
            ctx.beginPath();
            ctx.moveTo(mapped[0].px, padT + plotH);
            mapped.forEach(function (pt) { ctx.lineTo(pt.px, pt.py); });
            ctx.lineTo(mapped[mapped.length - 1].px, padT + plotH);
            ctx.closePath();
            const areaGrad = ctx.createLinearGradient(0, padT, 0, padT + plotH);
            areaGrad.addColorStop(0, pal.curveFillTop);
            areaGrad.addColorStop(1, pal.curveFillBottom);
            ctx.fillStyle = areaGrad;
            ctx.fill();

            ctx.beginPath();
            mapped.forEach(function (pt, idx) {
                if (idx === 0) ctx.moveTo(pt.px, pt.py);
                else ctx.lineTo(pt.px, pt.py);
            });
            ctx.strokeStyle = pal.curveLine;
            ctx.lineWidth = 2.2;
            ctx.stroke();
        }

        // Veri noktaları
        mapped.forEach(function (pt, idx) {
            const isEst = Boolean(pt.data.rec.is_estimated);
            const isHover = idx === state.chartHoverIdx;
            const radius = isHover ? 6 : 4;
            ctx.beginPath();
            ctx.arc(pt.px, pt.py, radius, 0, Math.PI * 2);
            if (isEst) {
                ctx.fillStyle = pal.bg;
                ctx.fill();
                ctx.strokeStyle = '#facc15';
                ctx.lineWidth = 2;
                ctx.stroke();
            } else {
                ctx.fillStyle = pal.curveLine;
                ctx.fill();
                ctx.strokeStyle = pal.bg;
                ctx.lineWidth = 1.5;
                ctx.stroke();
            }
            if (isHover) {
                ctx.beginPath();
                ctx.arc(pt.px, pt.py, radius + 3.5, 0, Math.PI * 2);
                ctx.strokeStyle = isEst ? 'rgba(250,204,21,0.5)' : 'rgba(79,219,200,0.45)';
                ctx.lineWidth = 2;
                ctx.stroke();
            }
        });

        // Hover tooltip
        if (state.chartHoverIdx >= 0 && state.chartHoverIdx < mapped.length) {
            const pt = mapped[state.chartHoverIdx];
            const rec = pt.data.rec;
            const l1 = 't = ' + fmtNum(pt.data.x, 2) + ' s' + (rec.is_estimated ? ' (Tahmini)' : '');
            const l2 = 'CFU/mL: ' + fmtSci(pt.data.cfu) + '  •  OD600: ' + fmtNum(pt.data.od, 3);
            const l3 = rec.note ? rec.note.slice(0, 38) : (POP_FORMAT_LABELS[rec.format] || rec.format);
            ctx.font = '10.5px Inter, sans-serif';
            const tw = Math.max(ctx.measureText(l1).width, ctx.measureText(l2).width, ctx.measureText(l3).width) + 18;
            const th = 50;
            let tx = pt.px + 10;
            if (tx + tw > cssW - 6) tx = pt.px - tw - 10;
            let ty = pt.py - th - 8;
            if (ty < 4) ty = pt.py + 10;
            ctx.fillStyle = isLightTheme() ? 'rgba(15, 23, 42, 0.92)' : 'rgba(12, 18, 40, 0.96)';
            ctx.strokeStyle = '#4fdbc8';
            ctx.lineWidth = 1;
            ctx.beginPath();
            ctx.roundRect ? ctx.roundRect(tx, ty, tw, th, 6) : ctx.rect(tx, ty, tw, th);
            ctx.fill();
            ctx.stroke();
            ctx.fillStyle = '#4fdbc8';
            ctx.font = 'bold 10.5px Inter, sans-serif';
            ctx.textAlign = 'left';
            ctx.fillText(l1, tx + 9, ty + 15);
            ctx.fillStyle = '#e2e8f8';
            ctx.font = '10px Inter, sans-serif';
            ctx.fillText(l2, tx + 9, ty + 30);
            ctx.fillStyle = '#94a3b8';
            ctx.fillText(l3, tx + 9, ty + 43);
        }

        ctx.restore();
    }

    // ── Canlı Önizleme Hesaplayıcıları ───────────────────────────────────────

    function updateWithdrawPreview() {
        const box = document.getElementById('erlen-withdraw-preview');
        const erlen = getSelectedErlen();
        if (!box || !erlen) return;
        const wInput = document.getElementById('erlen-withdraw-ml');
        const w = parseNum(wInput ? wInput.value : 0, 0);
        const total = totalVolumeOf(erlen);
        if (w <= 0) {
            box.innerHTML = '<span class="text-[#6b7394]">Çekim hacmi girin; bileşenlerden homojen azalma önizlemesi burada görünür.</span>';
            return;
        }
        if (total <= 0) {
            box.innerHTML = '<span class="text-[#ff5451] font-bold">Erlende çekilecek sıvı bulunmuyor.</span>';
            return;
        }
        if (w > total + 1e-6) {
            box.innerHTML = '<span class="text-[#ff5451] font-bold">Çekim hacmi (' + escHtml(fmtNum(w, 2)) + ' mL) mevcut hacmi (' + escHtml(fmtNum(total, 2)) + ' mL) aşamaz.</span>';
            return;
        }
        const ratioRemain = Math.max(0, (total - w) / total);
        const comps = Array.isArray(erlen.components) ? erlen.components : [];
        const rows = comps.map(function (c) {
            const v0 = parseNum(c.volume_ml, 0);
            const removed = v0 * (w / total);
            const remain = v0 * ratioRemain;
            return '<div class="flex items-center justify-between text-[11px]">'
                + '<span class="flex items-center gap-1.5 text-[#b0b8d0] truncate">'
                +   '<span class="w-2 h-2 rounded-full shrink-0" style="background:' + safeColor(c.color_hex) + '"></span>'
                +   escHtml(c.media_name)
                + '</span>'
                + '<span class="text-[#e2e8f8] font-mono shrink-0">'
                +   '-' + escHtml(fmtNum(removed, 2)) + ' mL &rarr; <b>' + escHtml(fmtNum(remain, 2)) + ' mL</b>'
                + '</span></div>';
        }).join('');

        let extraHtml = '';
        if (state.withdrawAutoReplenish) {
            const src = resolveMediaSource('replenish');
            const dil = (total - w) / total;
            extraHtml = '<div class="mt-2 pt-2 border-t border-[#1e2d4a] text-[11px] flex flex-wrap items-center justify-between gap-2">'
                + '<span class="text-[#4fdbc8] font-bold">+ ' + escHtml(fmtNum(w, 2)) + ' mL ' + escHtml(src.media_name || '(Besiyeri seçin)') + ' ile tamamlanacak</span>'
                + '<span class="text-[#facc15] font-mono">Seyrelme: &times;' + escHtml(fmtNum(dil, 3)) + ' (%' + escHtml(fmtNum((1 - dil) * 100, 1)) + ' yenileme)</span>'
                + '</div>';
        }
        box.innerHTML = '<div class="flex items-center justify-between text-[11px] mb-1.5">'
            + '<span class="text-[#6b7394] uppercase font-bold">Homojen Azalma Önizlemesi</span>'
            + '<span class="text-[#e2e8f8] font-mono">Kalan: <b>' + escHtml(fmtNum(total - w, 2)) + ' mL</b> (-%' + escHtml(fmtNum((w / total) * 100, 1)) + ')</span>'
            + '</div>'
            + '<div class="flex flex-col gap-1">' + rows + '</div>'
            + extraHtml;
    }

    function updateAddPreview() {
        const box = document.getElementById('erlen-add-preview');
        const erlen = getSelectedErlen();
        if (!box || !erlen) return;
        const valInput = document.getElementById('erlen-add-amount');
        const amountOrTarget = parseNum(valInput ? valInput.value : 0, 0);
        const total = totalVolumeOf(erlen);
        const cap = Math.max(1, parseNum(erlen.capacity_ml, 250));
        const isTopUp = state.addMode === 'topup';
        const src = resolveMediaSource('add');

        if (amountOrTarget <= 0) {
            box.innerHTML = '<span class="text-[#6b7394]">' + (isTopUp ? 'Hedef hacim (mL) girin.' : 'Eklenecek hacmi (mL) girin.') + '</span>';
            return;
        }
        const delta = isTopUp ? (amountOrTarget - total) : amountOrTarget;
        if (delta <= 1e-6) {
            box.innerHTML = '<span class="text-[#facc15] font-bold">Hedef hacim (' + escHtml(fmtNum(amountOrTarget, 2)) + ' mL) mevcut hacimden (' + escHtml(fmtNum(total, 2)) + ' mL) büyük olmalıdır.</span>';
            return;
        }
        const nextTotal = total + delta;
        if (nextTotal > cap + 1e-6) {
            box.innerHTML = '<span class="text-[#ff5451] font-bold">Yeni toplam hacim (' + escHtml(fmtNum(nextTotal, 2)) + ' mL) erlen kapasitesini (' + escHtml(fmtNum(cap, 0)) + ' mL) aşıyor!</span>';
            return;
        }
        const fillPct = (nextTotal / cap) * 100;
        const dil = total > 1e-6 ? (total / nextTotal) : 1.0;
        const warn = fillPct > 45
            ? '<div class="text-[11px] text-[#facc15] mt-1 font-bold">&#9888; Doluluk %45 üstüne çıkacak (%' + escHtml(fmtNum(fillPct, 1)) + ') — havalandırma azalabilir.</div>'
            : '';
        box.innerHTML = '<div class="flex flex-wrap items-center justify-between gap-2 text-[11px]">'
            + '<span class="text-[#34d399] font-bold">+' + escHtml(fmtNum(delta, 2)) + ' mL ' + escHtml(src.media_name || '(Besiyeri seçin)') + '</span>'
            + '<span class="text-[#e2e8f8] font-mono">' + escHtml(fmtNum(total, 1)) + ' &rarr; <b>' + escHtml(fmtNum(nextTotal, 1)) + ' mL</b> (%' + escHtml(fmtNum(fillPct, 1)) + ')</span>'
            + (total > 1e-6 ? '<span class="text-[#b0b8d0] font-mono">Seyrelme: &times;' + escHtml(fmtNum(dil, 3)) + '</span>' : '')
            + '</div>' + warn;
    }

    function updatePopPreview() {
        const box = document.getElementById('erlen-pop-preview');
        const erlen = getSelectedErlen();
        if (!box || !erlen) return;
        const fmtSel = document.getElementById('erlen-pop-format');
        const fmt = fmtSel ? fmtSel.value : 'OD600';
        const isSci = fmt === 'CFU_ML' || fmt === 'CELLS_ML';
        const odFactor = parseNum(erlen.od_to_cfu_factor, DEFAULT_OD_TO_CFU) || DEFAULT_OD_TO_CFU;

        let cfu = 0;
        if (isSci) {
            const m = parseNum((document.getElementById('erlen-pop-mantissa') || {}).value, NaN);
            const e = parseNum((document.getElementById('erlen-pop-exponent') || {}).value, NaN);
            if (!Number.isFinite(m) || !Number.isFinite(e) || m < 0) {
                box.innerHTML = '<span class="text-[#6b7394]">Katsayı (a) ve üs (b) girin (örn: 1.5 &times; 10^8).</span>';
                return;
            }
            cfu = normalizeToCfuClient(fmt, 0, m, e, odFactor);
        } else {
            const raw = parseNum((document.getElementById('erlen-pop-raw') || {}).value, NaN);
            if (!Number.isFinite(raw)) {
                box.innerHTML = '<span class="text-[#6b7394]">Ölçüm değeri girin; eşdeğer CFU/mL, Log10 ve OD600 anlık hesaplanır.</span>';
                return;
            }
            cfu = normalizeToCfuClient(fmt, raw, null, null, odFactor);
        }
        const od = odFactor > 0 ? cfu / odFactor : 0;
        const log10 = cfu > 0 ? Math.log10(cfu) : 0;
        const totalCells = cfu * totalVolumeOf(erlen);
        box.innerHTML = '<div class="flex flex-wrap gap-x-4 gap-y-1 text-[11px]">'
            + '<span class="text-[#6b7394]">CFU/mL: <b class="text-[#4fdbc8]">' + fmtSciHtml(cfu) + '</b></span>'
            + '<span class="text-[#6b7394]">Log10: <b class="text-[#e2e8f8]">' + escHtml(fmtNum(log10, 2)) + '</b></span>'
            + '<span class="text-[#6b7394]">OD600: <b class="text-[#e2e8f8]">' + escHtml(fmtNum(od, 3)) + '</b></span>'
            + '<span class="text-[#6b7394]">Toplam Hücre: <b class="text-[#34d399]">' + fmtSciHtml(totalCells) + '</b></span>'
            + '</div>';
    }

    // ── Ana Render Fonksiyonları ─────────────────────────────────────────────

    function buildSelectorStripHtml() {
        const sel = getSelectedErlen();
        const chips = state.erlenler.map(function (e) {
            const active = sel && String(e.id) === String(sel.id);
            const st = STATUS_META[e.status] || STATUS_META.INCUBATING;
            const vol = totalVolumeOf(e);
            const cap = parseNum(e.capacity_ml, 250);
            const mainMedia = (Array.isArray(e.components) && e.components.length) ? e.components[0].media_name : 'Boş';
            return '<button type="button" data-erlen-select="' + escHtml(e.id) + '" '
                + 'class="px-3 py-1.5 rounded-md border text-left transition-all flex items-center gap-2 shrink-0 '
                + (active
                    ? 'bg-[rgba(79,219,200,0.14)] border-[#4fdbc8] text-[#e2e8f8] shadow-[0_0_12px_rgba(79,219,200,0.18)]'
                    : 'bg-[#0c1228] border-[#1e2d4a] text-[#b0b8d0] hover:border-[#4fdbc8]/50 hover:text-[#e2e8f8]')
                + '">'
                + '<span class="w-2 h-2 rounded-full shrink-0" style="background:' + st.color + '" title="' + escHtml(st.label) + '"></span>'
                + '<span class="font-bold text-xs text-[#4fdbc8]">' + escHtml(e.code || 'E?') + '</span>'
                + '<span class="text-xs truncate max-w-[120px]">' + escHtml(e.label || mainMedia) + '</span>'
                + '<span class="text-[10px] font-mono text-[#6b7394]">' + escHtml(fmtNum(vol, 0)) + '/' + escHtml(fmtNum(cap, 0)) + 'mL</span>'
                + '</button>';
        }).join('');

        return '<div class="flex flex-wrap items-center justify-between gap-2 pb-2 border-b border-[#1e2d4a]">'
            + '<div class="flex items-center gap-2 overflow-x-auto py-0.5 flex-1 min-w-0">'
            + (chips || '<span class="text-xs text-[#6b7394]">Henüz erlen eklenmemiş.</span>')
            + '</div>'
            + '<div class="flex items-center gap-1.5 shrink-0">'
            + (sel
                ? '<button type="button" data-erlen-toggle-edit="1" class="px-2.5 py-1.5 rounded text-xs font-bold border border-[#1e2d4a] bg-[#0c1228] text-[#b0b8d0] hover:border-[#4fdbc8]/50 hover:text-[#4fdbc8] flex items-center gap-1 transition-colors">'
                    + '<span class="material-symbols-outlined text-[15px]">edit</span> Düzenle</button>'
                  + '<button type="button" data-erlen-delete="1" class="px-2.5 py-1.5 rounded text-xs font-bold border border-[#ff5451]/35 bg-[rgba(255,84,81,0.08)] text-[#ff5451] hover:bg-[#ff5451] hover:text-white flex items-center gap-1 transition-colors">'
                    + '<span class="material-symbols-outlined text-[15px]">delete</span> Sil</button>'
                : '')
            + '<button type="button" data-erlen-toggle-create="1" class="px-3 py-1.5 rounded text-xs font-bold bg-[#4fdbc8] text-[#0a2a26] hover:bg-[#3bc2af] shadow-[0_0_10px_rgba(79,219,200,0.22)] flex items-center gap-1 transition-colors">'
            +   '<span class="material-symbols-outlined text-[16px]">add</span> Yeni Erlen'
            + '</button>'
            + '</div>'
            + '</div>';
    }

    function buildCreateFormHtml() {
        if (!state.showCreateForm) return '';
        const capButtons = CAPACITY_PRESETS.map(function (c) {
            return '<button type="button" data-create-cap-preset="' + c + '" class="px-2 py-1 rounded text-[11px] font-bold border border-[#1e2d4a] bg-[#0c1228] text-[#b0b8d0] hover:border-[#4fdbc8] hover:text-[#4fdbc8]">' + c + ' mL</button>';
        }).join('');
        const statusOpts = Object.keys(STATUS_META).map(function (k) {
            return '<option value="' + k + '"' + (k === 'INCUBATING' ? ' selected' : '') + '>' + escHtml(STATUS_META[k].label) + '</option>';
        }).join('');

        return '<div class="glass-panel rounded-lg p-4 border border-[#4fdbc8]/35 bg-[#111a30]/80 flex flex-col gap-3">'
            + '<div class="flex items-center justify-between">'
            +   '<h4 class="text-xs font-bold uppercase tracking-wider text-[#4fdbc8] flex items-center gap-1.5"><span class="material-symbols-outlined text-[16px]">science</span> Yeni Sıvı Besiyeri Erleni Oluştur</h4>'
            +   '<button type="button" data-erlen-close-create="1" class="text-xs text-[#6b7394] hover:text-[#e2e8f8] font-bold">&times; Kapat</button>'
            + '</div>'
            + '<div class="grid grid-cols-12 gap-2.5">'
            +   '<div class="col-span-6 sm:col-span-2">'
            +     '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Kod (ops.)</label>'
            +     '<input id="erlen-new-code" type="text" placeholder="Otomatik" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            +   '</div>'
            +   '<div class="col-span-6 sm:col-span-4">'
            +     '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Etiket / Ad</label>'
            +     '<input id="erlen-new-label" type="text" placeholder="Örn: E. coli BL21 Ana Kültür" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            +   '</div>'
            +   '<div class="col-span-6 sm:col-span-3">'
            +     '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Organizma / Suş</label>'
            +     '<input id="erlen-new-org" type="text" placeholder="E. coli K-12" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            +   '</div>'
            +   '<div class="col-span-6 sm:col-span-3">'
            +     '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Durum</label>'
            +     '<select id="erlen-new-status" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">' + statusOpts + '</select>'
            +   '</div>'
            +   '<div class="col-span-12 sm:col-span-6">'
            +     '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Kapasite (mL)</label>'
            +     '<div class="flex items-center gap-1.5 flex-wrap">'
            +       capButtons
            +       '<input id="erlen-new-cap" type="number" min="1" step="any" value="250" class="w-24 bg-[#0c1228] border border-[#1e2d4a] rounded px-2 py-1 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            +     '</div>'
            +   '</div>'
            +   '<div class="col-span-4 sm:col-span-2">'
            +     '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Başlangıç (mL)</label>'
            +     '<input id="erlen-new-init" type="number" min="0" step="any" value="100" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            +   '</div>'
            +   '<div class="col-span-4 sm:col-span-2">'
            +     '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Sıcaklık (&deg;C)</label>'
            +     '<input id="erlen-new-temp" type="number" step="0.1" value="37" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            +   '</div>'
            +   '<div class="col-span-4 sm:col-span-2">'
            +     '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Çalkalama (RPM)</label>'
            +     '<input id="erlen-new-rpm" type="number" min="0" step="10" value="180" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            +   '</div>'
            + '</div>'
            + buildSourcePickerHtml('create', 'Başlangıç Besiyeri Kaynağı (Başlangıç Hacmi > 0 ise)')
            + '<div>'
            +   '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Notlar (ops.)</label>'
            +   '<input id="erlen-new-notes" type="text" placeholder="Antibiyotik, pH, inokülasyon notları..." class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            + '</div>'
            + '<div class="flex justify-end gap-2">'
            +   '<button type="button" data-erlen-close-create="1" class="px-3 py-1.5 rounded text-xs font-bold border border-[#1e2d4a] text-[#b0b8d0] hover:text-[#e2e8f8]">İptal</button>'
            +   '<button type="button" data-erlen-submit-create="1" class="px-4 py-1.5 rounded text-xs font-bold bg-[#4fdbc8] text-[#0a2a26] hover:bg-[#3bc2af]">Erlen Oluştur</button>'
            + '</div>'
            + '</div>';
    }

    function buildEditFormHtml(erlen) {
        if (!state.showEditForm || !erlen) return '';
        const statusOpts = Object.keys(STATUS_META).map(function (k) {
            return '<option value="' + k + '"' + (k === erlen.status ? ' selected' : '') + '>' + escHtml(STATUS_META[k].label) + '</option>';
        }).join('');
        return '<div class="glass-panel rounded-lg p-4 border border-[#8083ff]/40 bg-[#111a30]/80 flex flex-col gap-3">'
            + '<div class="flex items-center justify-between">'
            +   '<h4 class="text-xs font-bold uppercase tracking-wider text-[#8083ff] flex items-center gap-1.5"><span class="material-symbols-outlined text-[16px]">tune</span> Erlen Üstverisini Düzenle (' + escHtml(erlen.code) + ')</h4>'
            +   '<button type="button" data-erlen-close-edit="1" class="text-xs text-[#6b7394] hover:text-[#e2e8f8] font-bold">&times; Kapat</button>'
            + '</div>'
            + '<div class="grid grid-cols-12 gap-2.5">'
            +   '<div class="col-span-4 sm:col-span-2">'
            +     '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Kod</label>'
            +     '<input id="erlen-edit-code" type="text" value="' + escHtml(erlen.code || '') + '" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            +   '</div>'
            +   '<div class="col-span-8 sm:col-span-4">'
            +     '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Etiket / Ad</label>'
            +     '<input id="erlen-edit-label" type="text" value="' + escHtml(erlen.label || '') + '" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            +   '</div>'
            +   '<div class="col-span-6 sm:col-span-3">'
            +     '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Organizma</label>'
            +     '<input id="erlen-edit-org" type="text" value="' + escHtml(erlen.organism_name || '') + '" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            +   '</div>'
            +   '<div class="col-span-6 sm:col-span-3">'
            +     '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Durum</label>'
            +     '<select id="erlen-edit-status" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">' + statusOpts + '</select>'
            +   '</div>'
            +   '<div class="col-span-6 sm:col-span-3">'
            +     '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Hedef Çalışma Hacmi (mL)</label>'
            +     '<input id="erlen-edit-target" type="number" min="0.1" step="any" value="' + escHtml(fmtNum(erlen.target_working_volume_ml, 2)) + '" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            +   '</div>'
            +   '<div class="col-span-6 sm:col-span-3">'
            +     '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">OD600 &rarr; CFU/mL Katsayısı</label>'
            +     '<input id="erlen-edit-odfactor" type="number" min="1" step="any" value="' + escHtml(String(erlen.od_to_cfu_factor || DEFAULT_OD_TO_CFU)) + '" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            +   '</div>'
            +   '<div class="col-span-12 sm:col-span-6">'
            +     '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Notlar</label>'
            +     '<input id="erlen-edit-notes" type="text" value="' + escHtml(erlen.notes || '') + '" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            +   '</div>'
            + '</div>'
            + '<div class="flex justify-end gap-2">'
            +   '<button type="button" data-erlen-close-edit="1" class="px-3 py-1.5 rounded text-xs font-bold border border-[#1e2d4a] text-[#b0b8d0] hover:text-[#e2e8f8]">İptal</button>'
            +   '<button type="button" data-erlen-submit-edit="1" class="px-4 py-1.5 rounded text-xs font-bold bg-[#8083ff] text-white hover:bg-[#6b6ef5]">Değişiklikleri Kaydet</button>'
            + '</div>'
            + '</div>';
    }

    function buildHeroVisualAndConditionsHtml(erlen) {
        const cap = Math.max(1, parseNum(erlen.capacity_ml, 250));
        const vol = totalVolumeOf(erlen);
        const fillPct = clamp((vol / cap) * 100, 0, 100);
        const st = STATUS_META[erlen.status] || STATUS_META.INCUBATING;
        const comps = Array.isArray(erlen.components) ? erlen.components : [];
        const kin = computeKineticsClient(erlen);

        const aerationBadge = fillPct > 45
            ? '<span class="px-2 py-0.5 rounded text-[11px] font-bold bg-[rgba(255,84,81,0.14)] border border-[#ff5451]/45 text-[#ff5451] flex items-center gap-1"><span class="material-symbols-outlined text-[14px]">warning</span> Havalandırma Uyarısı (&gt;%45)</span>'
            : (fillPct > 40
                ? '<span class="px-2 py-0.5 rounded text-[11px] font-bold bg-[rgba(250,204,21,0.14)] border border-[#facc15]/40 text-[#facc15]">Sınırda (%40–45)</span>'
                : '<span class="px-2 py-0.5 rounded text-[11px] font-bold bg-[rgba(52,211,153,0.14)] border border-[#34d399]/40 text-[#34d399]">İdeal Havalandırma (&le;%40)</span>');

        const capButtons = CAPACITY_PRESETS.map(function (c) {
            const active = Math.abs(cap - c) < 0.01;
            return '<button type="button" data-cond-cap-preset="' + c + '" class="px-2 py-1 rounded text-[11px] font-bold border transition-colors '
                + (active
                    ? 'bg-[rgba(79,219,200,0.18)] border-[#4fdbc8] text-[#4fdbc8]'
                    : 'bg-[#0c1228] border-[#1e2d4a] text-[#b0b8d0] hover:border-[#4fdbc8]/60 hover:text-[#e2e8f8]')
                + '">' + c + '</button>';
        }).join('');

        // Homojen bileşim çubuğu
        let compBarHtml = '';
        let compListHtml = '';
        if (comps.length && vol > 1e-6) {
            compBarHtml = '<div class="w-full h-3 rounded-full overflow-hidden bg-[#080e1e] border border-[#1e2d4a] flex">'
                + comps.map(function (c) {
                    const pct = (parseNum(c.volume_ml, 0) / vol) * 100;
                    return '<div style="width:' + pct.toFixed(2) + '%;background:' + safeColor(c.color_hex) + '" title="' + escHtml(c.media_name + ': ' + fmtNum(c.volume_ml, 2) + ' mL (%' + fmtNum(pct, 1) + ')') + '"></div>';
                }).join('')
                + '</div>';
            compListHtml = '<div class="grid grid-cols-1 sm:grid-cols-2 gap-1.5">'
                + comps.map(function (c) {
                    const pct = (parseNum(c.volume_ml, 0) / vol) * 100;
                    const invBadge = c.inventory_id
                        ? '<span class="px-1.5 py-0.2 rounded text-[9px] font-bold bg-[rgba(79,219,200,0.12)] border border-[#4fdbc8]/35 text-[#4fdbc8] shrink-0">Envanter</span>'
                        : '';
                    return '<div class="flex items-center justify-between gap-2 px-2 py-1 rounded bg-[#0c1228]/80 border border-[#1e2d4a] text-[11px]">'
                        + '<div class="flex items-center gap-1.5 min-w-0">'
                        +   '<span class="w-2.5 h-2.5 rounded-full shrink-0" style="background:' + safeColor(c.color_hex) + '"></span>'
                        +   '<span class="text-[#e2e8f8] font-medium truncate" title="' + escHtml(c.media_name) + '">' + escHtml(c.media_name) + '</span>'
                        +   invBadge
                        + '</div>'
                        + '<span class="text-[#b0b8d0] font-mono shrink-0">' + escHtml(fmtNum(c.volume_ml, 2)) + ' mL <span class="text-[#6b7394]">(%' + escHtml(fmtNum(pct, 1)) + ')</span></span>'
                        + '</div>';
                }).join('')
                + '</div>';
        } else {
            compBarHtml = '<div class="w-full h-3 rounded-full bg-[#080e1e] border border-[#1e2d4a]"></div>';
            compListHtml = '<div class="text-xs text-[#6b7394] italic">Erlen şu an boş. Aşağıdaki "Ortam & Çekim" sekmesinden besiyeri ekleyebilirsiniz.</div>';
        }

        const statusOpts = Object.keys(STATUS_META).map(function (k) {
            return '<option value="' + k + '"' + (k === erlen.status ? ' selected' : '') + '>' + escHtml(STATUS_META[k].label) + '</option>';
        }).join('');

        return '<div class="grid grid-cols-12 gap-4">'
            // Sol: Hareketli Konik Erlenmeyer Canvas
            + '<div class="col-span-12 md:col-span-5 glass-panel rounded-lg p-3 border border-[#1e2d4a] flex flex-col items-center justify-between gap-2">'
            +   '<div class="w-full flex items-center justify-between gap-2">'
            +     '<div class="min-w-0">'
            +       '<div class="flex items-center gap-2">'
            +         '<span class="text-sm font-bold text-[#4fdbc8]">' + escHtml(erlen.code) + '</span>'
            +         '<span class="text-sm font-bold text-[#e2e8f8] truncate">' + escHtml(erlen.label || 'Sıvı Kültür Erleni') + '</span>'
            +       '</div>'
            +       (erlen.organism_name ? '<div class="text-[11px] text-[#b0b8d0] italic truncate">' + escHtml(erlen.organism_name) + '</div>' : '')
            +     '</div>'
            +     '<span class="px-2 py-0.5 rounded text-[10px] font-bold shrink-0" style="color:' + st.color + ';background:' + st.bg + ';border:1px solid ' + st.color + '44">' + escHtml(st.label) + '</span>'
            +   '</div>'
            +   '<div class="w-full h-[235px] relative">'
            +     '<canvas id="erlen-flask-canvas" class="w-full h-full block"></canvas>'
            +   '</div>'
            +   '<div class="w-full flex flex-wrap items-center justify-between gap-1.5 pt-1 border-t border-[#1e2d4a]">'
            +     aerationBadge
            +     (kin.latest_od600 !== null
                    ? '<span class="text-[11px] font-mono text-[#b0b8d0]">OD600: <b class="text-[#4fdbc8]">' + escHtml(fmtNum(kin.latest_od600, 3)) + '</b></span>'
                    : '<span class="text-[11px] text-[#6b7394]">OD600 ölçümü yok</span>')
            +   '</div>'
            + '</div>'
            // Sağ: Hacim & Koşullar + Homojen Bileşim
            + '<div class="col-span-12 md:col-span-7 flex flex-col gap-3">'
            +   '<div class="glass-panel rounded-lg p-3.5 border border-[#1e2d4a] flex flex-col gap-3">'
            +     '<div class="flex flex-wrap items-center justify-between gap-2">'
            +       '<span class="text-[11px] font-bold uppercase tracking-wider text-[#4fdbc8] flex items-center gap-1"><span class="material-symbols-outlined text-[15px]">thermostat</span> Kapasite & İnkübasyon Koşulları</span>'
            +       '<span class="text-[11px] font-mono text-[#b0b8d0]">Hedef: <b>' + escHtml(fmtNum(erlen.target_working_volume_ml, 1)) + ' mL</b></span>'
            +     '</div>'
            +     '<div class="flex flex-wrap items-center gap-1.5">'
            +       '<span class="text-[10px] font-bold uppercase text-[#6b7394] mr-1">Kapasite (mL):</span>'
            +       capButtons
            +       '<input id="erlen-cond-cap" type="number" min="1" step="any" value="' + escHtml(fmtNum(cap, 2)) + '" class="w-20 bg-[#0c1228] border border-[#1e2d4a] rounded px-2 py-1 text-xs font-mono text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]" title="Özel kapasite (mL)">'
            +     '</div>'
            +     '<div class="grid grid-cols-12 gap-2.5 items-end">'
            +       '<div class="col-span-6 sm:col-span-4">'
            +         '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Çalkalama (RPM): <span id="erlen-cond-rpm-lbl" class="text-[#4fdbc8] font-mono">' + escHtml(String(erlen.shaking_rpm || 0)) + '</span></label>'
            +         '<div class="flex items-center gap-1.5">'
            +           '<input id="erlen-cond-rpm-range" type="range" min="0" max="400" step="10" value="' + escHtml(String(erlen.shaking_rpm || 0)) + '" class="flex-1 accent-[#4fdbc8]">'
            +           '<input id="erlen-cond-rpm" type="number" min="0" max="1000" step="5" value="' + escHtml(String(erlen.shaking_rpm || 0)) + '" class="w-16 bg-[#0c1228] border border-[#1e2d4a] rounded px-1.5 py-1 text-xs font-mono text-[#e2e8f8]">'
            +         '</div>'
            +       '</div>'
            +       '<div class="col-span-6 sm:col-span-3">'
            +         '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Sıcaklık (&deg;C)</label>'
            +         '<input id="erlen-cond-temp" type="number" step="0.1" value="' + escHtml(fmtNum(erlen.temperature_c, 1)) + '" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2 py-1 text-xs font-mono text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            +       '</div>'
            +       '<div class="col-span-6 sm:col-span-3">'
            +         '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Durum</label>'
            +         '<select id="erlen-cond-status" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2 py-1 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">' + statusOpts + '</select>'
            +       '</div>'
            +       '<div class="col-span-6 sm:col-span-2">'
            +         '<button type="button" data-erlen-save-cond="1" class="w-full px-2.5 py-1.5 rounded text-xs font-bold bg-[rgba(79,219,200,0.14)] border border-[#4fdbc8]/45 text-[#4fdbc8] hover:bg-[#4fdbc8] hover:text-[#0a2a26] transition-colors">Kaydet</button>'
            +       '</div>'
            +     '</div>'
            +   '</div>'
            +   '<div class="glass-panel rounded-lg p-3.5 border border-[#1e2d4a] flex flex-col gap-2.5 flex-1">'
            +     '<div class="flex items-center justify-between">'
            +       '<span class="text-[11px] font-bold uppercase tracking-wider text-[#4fdbc8] flex items-center gap-1"><span class="material-symbols-outlined text-[15px]">water_drop</span> Anlık Homojen Bileşim</span>'
            +       '<span class="text-xs font-mono text-[#e2e8f8]"><b>' + escHtml(fmtNum(vol, 2)) + ' mL</b> <span class="text-[#6b7394]">(' + comps.length + ' bileşen)</span></span>'
            +     '</div>'
            +     compBarHtml
            +     compListHtml
            +     (erlen.notes ? '<div class="text-[11px] text-[#6b7394] pt-1 border-t border-[#1e2d4a]">Not: ' + escHtml(erlen.notes) + '</div>' : '')
            +   '</div>'
            + '</div>'
            + '</div>';
    }

    function buildSubTabsNavHtml(erlen) {
        const popCount = Array.isArray(erlen.population_history) ? erlen.population_history.length : 0;
        const histCount = Array.isArray(erlen.media_history) ? erlen.media_history.length : 0;
        const tabBtn = function (id, label, icon, badge) {
            const active = state.activeSubTab === id;
            return '<button type="button" data-erlen-subtab="' + id + '" class="px-3.5 py-2 text-xs font-bold border-b-2 flex items-center gap-1.5 transition-colors '
                + (active
                    ? 'border-[#4fdbc8] text-[#4fdbc8] bg-[rgba(79,219,200,0.06)]'
                    : 'border-transparent text-[#6b7394] hover:text-[#e2e8f8]')
                + '"><span class="material-symbols-outlined text-[16px]">' + icon + '</span>' + escHtml(label)
                + (badge !== undefined ? ' <span class="text-[10px] opacity-80">(' + badge + ')</span>' : '')
                + '</button>';
        };
        return '<div class="flex flex-wrap items-center gap-1 border-b border-[#1e2d4a]">'
            + tabBtn('ortam', 'Ortam & Çekim', 'swap_vert')
            + tabBtn('populasyon', 'Popülasyon & Büyüme Eğrisi', 'show_chart', popCount)
            + tabBtn('gecmis', 'Değişim Geçmişi', 'history', histCount)
            + '</div>';
    }

    // ── Alt Sekme 1: Ortam & Çekim ───────────────────────────────────────────

    function buildOrtamSubTabHtml(erlen) {
        const total = totalVolumeOf(erlen);
        const cap = Math.max(1, parseNum(erlen.capacity_ml, 250));
        const purposeOpts = WITHDRAW_PURPOSES.map(function (p) {
            return '<option value="' + escHtml(p) + '">' + escHtml(p) + '</option>';
        }).join('');

        return '<div class="grid grid-cols-12 gap-4">'
            // Sol Kart: Homojen Ortam Çekimi + Otomatik Tamamlama
            + '<div class="col-span-12 lg:col-span-6 glass-panel rounded-lg p-4 border border-[#1e2d4a] flex flex-col gap-3">'
            +   '<div class="flex items-center justify-between">'
            +     '<h4 class="text-xs font-bold uppercase tracking-wider text-[#f97316] flex items-center gap-1.5"><span class="material-symbols-outlined text-[16px]">colorize</span> Homojen Ortam Çekimi</h4>'
            +     '<span class="text-[11px] font-mono text-[#6b7394]">Mevcut: ' + escHtml(fmtNum(total, 2)) + ' mL</span>'
            +   '</div>'
            +   '<div class="grid grid-cols-12 gap-2.5">'
            +     '<div class="col-span-12 sm:col-span-6">'
            +       '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Çekim Hacmi (mL)</label>'
            +       '<div class="flex items-center gap-1.5">'
            +         '<input id="erlen-withdraw-ml" type="number" min="0.01" step="any" placeholder="Örn: 10" class="flex-1 min-w-0 bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs font-mono text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            +         '<button type="button" data-withdraw-pct="10" class="px-2 py-1.5 rounded text-[11px] font-bold bg-[#0c1228] border border-[#1e2d4a] text-[#b0b8d0] hover:border-[#4fdbc8] hover:text-[#4fdbc8]">%10</button>'
            +         '<button type="button" data-withdraw-pct="25" class="px-2 py-1.5 rounded text-[11px] font-bold bg-[#0c1228] border border-[#1e2d4a] text-[#b0b8d0] hover:border-[#4fdbc8] hover:text-[#4fdbc8]">%25</button>'
            +         '<button type="button" data-withdraw-pct="50" class="px-2 py-1.5 rounded text-[11px] font-bold bg-[#0c1228] border border-[#1e2d4a] text-[#b0b8d0] hover:border-[#4fdbc8] hover:text-[#4fdbc8]">%50</button>'
            +       '</div>'
            +     '</div>'
            +     '<div class="col-span-12 sm:col-span-6">'
            +       '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Çekim Amacı</label>'
            +       '<select id="erlen-withdraw-purpose" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">' + purposeOpts + '</select>'
            +     '</div>'
            +   '</div>'
            +   '<label class="flex items-center gap-2.5 p-2.5 rounded border cursor-pointer transition-colors '
            +     (state.withdrawAutoReplenish ? 'bg-[rgba(79,219,200,0.10)] border-[#4fdbc8]/45' : 'bg-[#0c1228]/70 border-[#1e2d4a]') + '">'
            +     '<input id="erlen-withdraw-auto" type="checkbox" class="accent-[#4fdbc8] w-4 h-4"' + (state.withdrawAutoReplenish ? ' checked' : '') + '>'
            +     '<div class="text-xs">'
            +       '<div class="font-bold text-[#e2e8f8]">Çekilen Hacmi Otomatik Besiyeri ile Tamamla</div>'
            +       '<div class="text-[10px] text-[#6b7394]">Aynı işlemde eşit hacimde taze besiyeri ekler ve seyrelme oranını kaydeder.</div>'
            +     '</div>'
            +   '</label>'
            +   '<div id="erlen-replenish-source-wrap" class="' + (state.withdrawAutoReplenish ? '' : 'hidden') + ' flex flex-col gap-2">'
            +     buildSourcePickerHtml('replenish', 'Tamamlama Besiyeri Kaynağı')
            +     '<label class="flex items-center gap-2 text-[11px] text-[#b0b8d0] cursor-pointer">'
            +       '<input id="erlen-withdraw-estpop" type="checkbox" class="accent-[#4fdbc8]" checked>'
            +       '<span>Seyrelme sonrası tahmini popülasyon kaydı oluştur</span>'
            +     '</label>'
            +   '</div>'
            +   '<div class="grid grid-cols-12 gap-2">'
            +     '<div class="col-span-5">'
            +       '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Geçen Süre (s, ops.)</label>'
            +       '<input id="erlen-withdraw-hours" type="number" min="0" step="0.1" placeholder="Otomatik" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs font-mono text-[#e2e8f8]">'
            +     '</div>'
            +     '<div class="col-span-7">'
            +       '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Not (ops.)</label>'
            +       '<input id="erlen-withdraw-note" type="text" placeholder="Örn: 3. saat örneklemesi" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8]">'
            +     '</div>'
            +   '</div>'
            +   '<div id="erlen-withdraw-preview" class="rounded bg-[#080e1e]/80 border border-[#1e2d4a] p-2.5 text-xs"></div>'
            +   '<button type="button" data-erlen-submit-withdraw="1" class="w-full py-2 rounded text-xs font-bold bg-[#f97316] text-white hover:bg-[#ea580c] transition-colors flex items-center justify-center gap-1.5">'
            +     '<span class="material-symbols-outlined text-[16px]">science</span>'
            +     '<span id="erlen-withdraw-btn-label">' + (state.withdrawAutoReplenish ? 'Çek ve Otomatik Tamamla' : 'Homojen Çekimi Uygula') + '</span>'
            +   '</button>'
            + '</div>'
            // Sağ Kart: Yeni Besiyeri Ekle / Hedef Hacme Tamamla
            + '<div class="col-span-12 lg:col-span-6 glass-panel rounded-lg p-4 border border-[#1e2d4a] flex flex-col gap-3">'
            +   '<div class="flex items-center justify-between gap-2">'
            +     '<h4 class="text-xs font-bold uppercase tracking-wider text-[#34d399] flex items-center gap-1.5"><span class="material-symbols-outlined text-[16px]">add_circle</span> Besiyeri Ekle / Hacme Tamamla</h4>'
            +     '<span class="text-[11px] font-mono text-[#6b7394]">Maks: ' + escHtml(fmtNum(cap, 0)) + ' mL</span>'
            +   '</div>'
            +   '<div class="grid grid-cols-2 gap-1.5 p-1 rounded bg-[#080e1e] border border-[#1e2d4a]">'
            +     '<button type="button" data-erlen-addmode="add" class="py-1.5 rounded text-xs font-bold transition-colors '
            +       (state.addMode === 'add' ? 'bg-[rgba(52,211,153,0.18)] text-[#34d399] border border-[#34d399]/45' : 'text-[#6b7394] hover:text-[#e2e8f8]') + '">Hacim Ekle (+mL)</button>'
            +     '<button type="button" data-erlen-addmode="topup" class="py-1.5 rounded text-xs font-bold transition-colors '
            +       (state.addMode === 'topup' ? 'bg-[rgba(168,85,247,0.20)] text-[#c084fc] border border-[#a855f7]/45' : 'text-[#6b7394] hover:text-[#e2e8f8]') + '">Hedef Hacme Tamamla (&rarr;mL)</button>'
            +   '</div>'
            +   '<div class="flex items-end gap-2">'
            +     '<div class="flex-1">'
            +       '<label id="erlen-add-amount-lbl" class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">'
            +         (state.addMode === 'topup' ? 'Hedef Toplam Hacim (mL)' : 'Eklenecek Hacim (+mL)')
            +       '</label>'
            +       '<input id="erlen-add-amount" type="number" min="0.01" step="any" placeholder="' + (state.addMode === 'topup' ? escHtml(fmtNum(cap * 0.4, 0)) : 'Örn: 25') + '" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs font-mono text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            +     '</div>'
            +     (state.addMode === 'topup'
                    ? '<button type="button" data-add-quick-target="' + escHtml(fmtNum(cap * 0.4, 2)) + '" class="px-2.5 py-1.5 rounded text-[11px] font-bold bg-[#0c1228] border border-[#4fdbc8]/40 text-[#4fdbc8] hover:bg-[#4fdbc8] hover:text-[#0a2a26] whitespace-nowrap">%40 (' + escHtml(fmtNum(cap * 0.4, 0)) + ' mL)</button>'
                    : '<button type="button" data-add-quick-delta="10" class="px-2 py-1.5 rounded text-[11px] font-bold bg-[#0c1228] border border-[#1e2d4a] text-[#b0b8d0] hover:border-[#4fdbc8] hover:text-[#4fdbc8]">+10</button>'
                      + '<button type="button" data-add-quick-delta="25" class="px-2 py-1.5 rounded text-[11px] font-bold bg-[#0c1228] border border-[#1e2d4a] text-[#b0b8d0] hover:border-[#4fdbc8] hover:text-[#4fdbc8]">+25</button>'
                      + '<button type="button" data-add-quick-delta="50" class="px-2 py-1.5 rounded text-[11px] font-bold bg-[#0c1228] border border-[#1e2d4a] text-[#b0b8d0] hover:border-[#4fdbc8] hover:text-[#4fdbc8]">+50</button>')
            +   '</div>'
            +   buildSourcePickerHtml('add', 'Eklenecek Besiyeri / Takviye Kaynağı')
            +   '<label class="flex items-center gap-2 text-[11px] text-[#b0b8d0] cursor-pointer">'
            +     '<input id="erlen-add-estpop" type="checkbox" class="accent-[#4fdbc8]">'
            +     '<span>Seyrelme sonrası tahmini popülasyon kaydı ekle</span>'
            +   '</label>'
            +   '<div class="grid grid-cols-12 gap-2">'
            +     '<div class="col-span-5">'
            +       '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Geçen Süre (s, ops.)</label>'
            +       '<input id="erlen-add-hours" type="number" min="0" step="0.1" placeholder="Otomatik" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs font-mono text-[#e2e8f8]">'
            +     '</div>'
            +     '<div class="col-span-7">'
            +       '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Not (ops.)</label>'
            +       '<input id="erlen-add-note" type="text" placeholder="Örn: Glukoz takviyesi" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8]">'
            +     '</div>'
            +   '</div>'
            +   '<div id="erlen-add-preview" class="rounded bg-[#080e1e]/80 border border-[#1e2d4a] p-2.5 text-xs"></div>'
            +   '<button type="button" data-erlen-submit-add="1" class="w-full py-2 rounded text-xs font-bold bg-[#34d399] text-[#052e16] hover:bg-[#22c55e] transition-colors flex items-center justify-center gap-1.5">'
            +     '<span class="material-symbols-outlined text-[16px]">water_drop</span>'
            +     '<span>' + (state.addMode === 'topup' ? 'Hedef Hacme Tamamla' : 'Besiyeri Ekle') + '</span>'
            +   '</button>'
            + '</div>'
            + '</div>';
    }

    // ── Alt Sekme 2: Popülasyon & Büyüme Eğrisi ──────────────────────────────

    function buildPopulasyonSubTabHtml(erlen) {
        const kin = computeKineticsClient(erlen);
        const vol = totalVolumeOf(erlen);
        const sorted = sortedPopHistory(erlen);
        const reversed = sorted.slice().reverse();
        const editingRec = state.editingPopId
            ? sorted.find(function (r) { return String(r.id) === String(state.editingPopId); })
            : null;
        const selFmt = editingRec ? editingRec.format : 'OD600';
        const isSci = selFmt === 'CFU_ML' || selFmt === 'CELLS_ML';

        let editMantissa = '';
        let editExp = '8';
        let editRaw = '';
        if (editingRec) {
            if (isSci) {
                if (editingRec.mantissa !== null && editingRec.mantissa !== undefined && editingRec.exponent !== null && editingRec.exponent !== undefined) {
                    editMantissa = String(editingRec.mantissa);
                    editExp = String(editingRec.exponent);
                } else {
                    const p = toSciParts(editingRec.raw_value || editingRec.normalized_cfu_ml);
                    editMantissa = String(p.mantissa);
                    editExp = String(p.exponent);
                }
            } else {
                editRaw = String(editingRec.raw_value !== undefined ? editingRec.raw_value : '');
            }
        }

        const tdStr = kin.doubling_time_min !== null
            ? (kin.doubling_time_min >= 120
                ? fmtNum(kin.doubling_time_min / 60, 2) + ' saat'
                : fmtNum(kin.doubling_time_min, 1) + ' dk')
            : '-';

        const fmtOpts = Object.keys(POP_FORMAT_LABELS).map(function (k) {
            return '<option value="' + k + '"' + (k === selFmt ? ' selected' : '') + '>' + escHtml(POP_FORMAT_LABELS[k]) + '</option>';
        }).join('');

        const odFactor = parseNum(erlen.od_to_cfu_factor, DEFAULT_OD_TO_CFU) || DEFAULT_OD_TO_CFU;
        const rowsHtml = reversed.length
            ? reversed.map(function (rec) {
                const cfu = parseNum(rec.normalized_cfu_ml, 0);
                const od = rec.format === 'OD600' ? parseNum(rec.raw_value, 0) : (cfu / odFactor);
                const rawDisplay = (rec.format === 'CFU_ML' || rec.format === 'CELLS_ML')
                    ? (rec.mantissa != null && rec.exponent != null
                        ? escHtml(fmtNum(rec.mantissa, 2)) + ' &times; 10<sup>' + escHtml(String(rec.exponent)) + '</sup>'
                        : fmtSciHtml(rec.raw_value))
                    : escHtml(fmtNum(rec.raw_value, 4));
                const badges = (rec.is_estimated
                    ? '<span class="px-1.5 py-0.5 rounded text-[9px] font-bold bg-[rgba(250,204,21,0.14)] border border-[#facc15]/40 text-[#facc15]">Tahmini</span>'
                    : '')
                    + (rec.is_edited
                        ? '<span class="px-1.5 py-0.5 rounded text-[9px] font-bold bg-[rgba(128,131,255,0.16)] border border-[#8083ff]/40 text-[#8083ff]">Güncellendi</span>'
                        : '');
                return '<tr class="border-b border-[#1e2d4a] hover:bg-[rgba(79,219,200,0.04)]">'
                    + '<td class="px-3 py-2 font-mono text-xs text-[#e2e8f8] whitespace-nowrap">t = ' + escHtml(fmtNum(rec.elapsed_hours, 2)) + ' s'
                    +   '<div class="text-[10px] text-[#6b7394]">' + escHtml(fmtTimestamp(rec.timestamp)) + '</div></td>'
                    + '<td class="px-3 py-2 text-xs text-[#b0b8d0]">'
                    +   '<span class="font-bold text-[#e2e8f8]">' + rawDisplay + '</span> '
                    +   '<span class="text-[10px] text-[#6b7394]">' + escHtml(POP_FORMAT_LABELS[rec.format] || rec.format) + '</span>'
                    +   (badges ? '<div class="flex gap-1 mt-0.5">' + badges + '</div>' : '')
                    + '</td>'
                    + '<td class="px-3 py-2 font-mono text-xs text-[#4fdbc8] whitespace-nowrap">' + fmtSciHtml(cfu) + '</td>'
                    + '<td class="px-3 py-2 font-mono text-xs text-[#e2e8f8] whitespace-nowrap">' + escHtml(fmtNum(od, 3)) + '</td>'
                    + '<td class="px-3 py-2 text-xs text-[#6b7394] max-w-[160px] truncate" title="' + escHtml(rec.note || '') + '">' + escHtml(rec.note || '-') + '</td>'
                    + '<td class="px-3 py-2 text-right whitespace-nowrap">'
                    +   '<button type="button" data-pop-edit="' + escHtml(rec.id) + '" class="p-1 text-[#4fdbc8] hover:bg-[rgba(79,219,200,0.12)] rounded mr-1" title="Düzenle / Güncelle"><span class="material-symbols-outlined text-[16px]">edit</span></button>'
                    +   '<button type="button" data-pop-delete="' + escHtml(rec.id) + '" class="p-1 text-[#ff5451] hover:bg-[rgba(255,84,81,0.12)] rounded" title="Sil"><span class="material-symbols-outlined text-[16px]">delete</span></button>'
                    + '</td>'
                    + '</tr>';
            }).join('')
            : '<tr><td colspan="6" class="px-4 py-6 text-center text-xs text-[#6b7394]">Henüz popülasyon ölçümü kaydedilmedi.</td></tr>';

        return '<div class="flex flex-col gap-4">'
            // 4 KPI Kartı
            + '<div class="grid grid-cols-2 lg:grid-cols-4 gap-3">'
            +   '<div class="glass-panel rounded-lg p-3 border border-[#1e2d4a]">'
            +     '<div class="text-[10px] font-bold uppercase text-[#6b7394]">Son Yoğunluk</div>'
            +     '<div class="text-sm font-bold text-[#4fdbc8] font-mono mt-1">' + (kin.latest_cfu_ml !== null ? fmtSciHtml(kin.latest_cfu_ml) + ' <span class="text-[10px] text-[#6b7394]">CFU/mL</span>' : '-') + '</div>'
            +     '<div class="text-[11px] text-[#b0b8d0] font-mono mt-0.5">' + (kin.latest_od600 !== null ? 'OD600: ' + escHtml(fmtNum(kin.latest_od600, 3)) : 'Ölçüm yok') + '</div>'
            +   '</div>'
            +   '<div class="glass-panel rounded-lg p-3 border border-[#1e2d4a]">'
            +     '<div class="text-[10px] font-bold uppercase text-[#6b7394]">Toplam Hücre (C &times; V)</div>'
            +     '<div class="text-sm font-bold text-[#34d399] font-mono mt-1">' + (kin.total_cells !== null ? fmtSciHtml(kin.total_cells) : '-') + '</div>'
            +     '<div class="text-[11px] text-[#6b7394] font-mono mt-0.5">Hacim: ' + escHtml(fmtNum(vol, 1)) + ' mL</div>'
            +   '</div>'
            +   '<div class="glass-panel rounded-lg p-3 border border-[#1e2d4a]">'
            +     '<div class="text-[10px] font-bold uppercase text-[#6b7394]">Büyüme Hızı (&mu;)</div>'
            +     '<div class="text-sm font-bold text-[#8083ff] font-mono mt-1">' + (kin.mu_per_hour !== null ? escHtml(fmtNum(kin.mu_per_hour, 4)) + ' saat<sup>-1</sup>' : '-') + '</div>'
            +     '<div class="text-[11px] text-[#6b7394] mt-0.5">ln(N<sub>2</sub>/N<sub>1</sub>) / &Delta;t</div>'
            +   '</div>'
            +   '<div class="glass-panel rounded-lg p-3 border border-[#1e2d4a]">'
            +     '<div class="text-[10px] font-bold uppercase text-[#6b7394]">İkiye Katlanma (t<sub>d</sub>)</div>'
            +     '<div class="text-sm font-bold text-[#facc15] font-mono mt-1">' + escHtml(tdStr) + '</div>'
            +     '<div class="text-[11px] text-[#6b7394] mt-0.5">ln(2) / &mu;</div>'
            +   '</div>'
            + '</div>'
            // Büyüme Eğrisi Grafiği
            + '<div class="glass-panel rounded-lg p-3.5 border border-[#1e2d4a] flex flex-col gap-2">'
            +   '<div class="flex flex-wrap items-center justify-between gap-2">'
            +     '<div class="flex items-center gap-2">'
            +       '<span class="text-xs font-bold uppercase tracking-wider text-[#4fdbc8] flex items-center gap-1"><span class="material-symbols-outlined text-[16px]">show_chart</span> Büyüme Eğrisi</span>'
            +       '<span class="text-[10px] text-[#6b7394]">(&bull; Ölçüm &nbsp; &#9675; Tahmini &nbsp; &#9478; Ortam Yenileme)</span>'
            +     '</div>'
            +     '<div class="flex items-center gap-1 bg-[#080e1e] p-0.5 rounded border border-[#1e2d4a]">'
            +       '<button type="button" data-chart-axis="LOG10" class="px-2.5 py-1 rounded text-[11px] font-bold ' + (state.chartAxisMode === 'LOG10' ? 'bg-[rgba(79,219,200,0.18)] text-[#4fdbc8]' : 'text-[#6b7394] hover:text-[#e2e8f8]') + '">Log10 (CFU/mL)</button>'
            +       '<button type="button" data-chart-axis="OD600" class="px-2.5 py-1 rounded text-[11px] font-bold ' + (state.chartAxisMode === 'OD600' ? 'bg-[rgba(79,219,200,0.18)] text-[#4fdbc8]' : 'text-[#6b7394] hover:text-[#e2e8f8]') + '">OD600</button>'
            +     '</div>'
            +   '</div>'
            +   '<div class="w-full h-[225px] relative">'
            +     '<canvas id="erlen-growth-canvas" class="w-full h-full block cursor-crosshair"></canvas>'
            +   '</div>'
            + '</div>'
            // Çoklu Format Ölçüm Giriş / Güncelleme Formu
            + '<div class="glass-panel rounded-lg p-4 border ' + (editingRec ? 'border-[#8083ff]/50' : 'border-[#1e2d4a]') + ' flex flex-col gap-3">'
            +   '<div class="flex items-center justify-between">'
            +     '<h4 class="text-xs font-bold uppercase tracking-wider ' + (editingRec ? 'text-[#8083ff]' : 'text-[#4fdbc8]') + ' flex items-center gap-1.5">'
            +       '<span class="material-symbols-outlined text-[16px]">' + (editingRec ? 'edit' : 'add_chart') + '</span> '
            +       (editingRec ? 'Popülasyon Kaydını Güncelle' : 'Yeni Popülasyon Ölçümü Ekle')
            +     '</h4>'
            +     (editingRec ? '<button type="button" data-pop-cancel-edit="1" class="text-xs text-[#6b7394] hover:text-[#e2e8f8] font-bold">Düzenlemeyi İptal Et</button>' : '')
            +   '</div>'
            +   '<div class="grid grid-cols-12 gap-2.5 items-end">'
            +     '<div class="col-span-12 sm:col-span-3">'
            +       '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Ölçüm Formatı</label>'
            +       '<select id="erlen-pop-format" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">' + fmtOpts + '</select>'
            +     '</div>'
            +     '<div id="erlen-pop-raw-wrap" class="col-span-12 sm:col-span-3 ' + (isSci ? 'hidden' : '') + '">'
            +       '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Değer</label>'
            +       '<input id="erlen-pop-raw" type="number" step="any" value="' + escHtml(editRaw) + '" placeholder="Örn: 0.65" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs font-mono text-[#e2e8f8] focus:outline-none focus:border-[#4fdbc8]">'
            +     '</div>'
            +     '<div id="erlen-pop-sci-wrap" class="col-span-12 sm:col-span-3 ' + (isSci ? '' : 'hidden') + '">'
            +       '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Bilimsel Değer (a &times; 10<sup>b</sup>)</label>'
            +       '<div class="flex items-center gap-1">'
            +         '<input id="erlen-pop-mantissa" type="number" min="0" step="any" value="' + escHtml(editMantissa) + '" placeholder="1.5" class="w-20 bg-[#0c1228] border border-[#1e2d4a] rounded px-2 py-1.5 text-xs font-mono text-[#e2e8f8]">'
            +         '<span class="text-xs text-[#6b7394] font-bold">&times;10^</span>'
            +         '<input id="erlen-pop-exponent" type="number" min="-30" max="30" step="1" value="' + escHtml(editExp) + '" placeholder="8" class="w-16 bg-[#0c1228] border border-[#1e2d4a] rounded px-2 py-1.5 text-xs font-mono text-[#e2e8f8]">'
            +       '</div>'
            +     '</div>'
            +     '<div class="col-span-5 sm:col-span-2">'
            +       '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Süre (saat)</label>'
            +       '<input id="erlen-pop-hours" type="number" min="0" step="0.1" value="' + escHtml(editingRec ? fmtNum(editingRec.elapsed_hours, 2) : '') + '" placeholder="Otomatik" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs font-mono text-[#e2e8f8]">'
            +     '</div>'
            +     '<div class="col-span-7 sm:col-span-2">'
            +       '<label class="block text-[10px] font-bold uppercase text-[#6b7394] mb-1">Not</label>'
            +       '<input id="erlen-pop-note" type="text" value="' + escHtml(editingRec ? (editingRec.note || '') : '') + '" placeholder="Opsiyonel" class="w-full bg-[#0c1228] border border-[#1e2d4a] rounded px-2.5 py-1.5 text-xs text-[#e2e8f8]">'
            +     '</div>'
            +     '<div class="col-span-12 sm:col-span-2">'
            +       '<button type="button" data-erlen-submit-pop="1" class="w-full py-1.5 rounded text-xs font-bold ' + (editingRec ? 'bg-[#8083ff] text-white hover:bg-[#6b6ef5]' : 'bg-[#4fdbc8] text-[#0a2a26] hover:bg-[#3bc2af]') + ' transition-colors">'
            +         (editingRec ? 'Güncelle' : 'Ölçüm Ekle')
            +       '</button>'
            +     '</div>'
            +   '</div>'
            +   '<div id="erlen-pop-preview" class="rounded bg-[#080e1e]/80 border border-[#1e2d4a] px-3 py-2 text-xs"></div>'
            + '</div>'
            // Geçmiş Tablosu
            + '<div class="glass-panel rounded-lg border border-[#1e2d4a] overflow-x-auto">'
            +   '<table class="w-full text-left">'
            +     '<thead class="text-[10px] font-bold uppercase text-[#6b7394] border-b border-[#1e2d4a] bg-[#0c1228]/80">'
            +       '<tr><th class="px-3 py-2">Zaman</th><th class="px-3 py-2">Ölçüm</th><th class="px-3 py-2">CFU/mL</th><th class="px-3 py-2">OD600</th><th class="px-3 py-2">Not</th><th class="px-3 py-2 text-right">İşlem</th></tr>'
            +     '</thead>'
            +     '<tbody>' + rowsHtml + '</tbody>'
            +   '</table>'
            + '</div>'
            + '</div>';
    }

    // ── Alt Sekme 3: Değişim Geçmişi ─────────────────────────────────────────

    function buildGecmisSubTabHtml(erlen) {
        const events = Array.isArray(erlen.media_history) ? erlen.media_history : [];
        let totalWithdrawn = 0;
        let totalAdded = 0;
        let originalFraction = 1.0;

        events.forEach(function (ev) {
            if (!ev) return;
            totalWithdrawn += Math.max(0, parseNum(ev.delta_withdraw_ml, 0));
            if (ev.event_type !== 'INITIAL_FILL') {
                totalAdded += Math.max(0, parseNum(ev.delta_add_ml, 0));
                const dil = parseNum(ev.dilution_ratio, 1);
                if (dil > 0 && dil < 1) originalFraction *= dil;
            }
        });
        const renewalPct = clamp((1 - originalFraction) * 100, 0, 100);

        const timelineHtml = events.length
            ? events.slice().reverse().map(function (ev) {
                const meta = EVENT_META[ev.event_type] || { label: ev.event_type || 'İşlem', color: '#4fdbc8', bg: 'rgba(79,219,200,0.12)' };
                const snaps = Array.isArray(ev.composition_snapshot) ? ev.composition_snapshot : [];
                const snapTags = snaps.map(function (s) {
                    return '<span class="inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-[10px] bg-[#080e1e] border border-[#1e2d4a] text-[#b0b8d0]">'
                        + '<span class="w-2 h-2 rounded-full" style="background:' + safeColor(s.color_hex) + '"></span>'
                        + escHtml(s.media_name) + ' <b class="text-[#e2e8f8]">' + escHtml(fmtNum(s.volume_ml, 1)) + ' mL</b> (%' + escHtml(fmtNum(s.percent, 1)) + ')'
                        + '</span>';
                }).join('');

                const dil = parseNum(ev.dilution_ratio, 1);
                const dilBadge = dil > 0 && dil < 0.999
                    ? '<span class="px-2 py-0.5 rounded text-[10px] font-mono font-bold bg-[rgba(250,204,21,0.12)] border border-[#facc15]/35 text-[#facc15]">Seyrelme &times;' + escHtml(fmtNum(dil, 3)) + ' (-%' + escHtml(fmtNum((1 - dil) * 100, 1)) + ')</span>'
                    : '';

                return '<div class="glass-panel rounded-lg p-3 border border-[#1e2d4a] flex flex-col gap-2">'
                    + '<div class="flex flex-wrap items-center justify-between gap-2">'
                    +   '<div class="flex flex-wrap items-center gap-2">'
                    +     '<span class="px-2 py-0.5 rounded text-[10px] font-bold" style="color:' + meta.color + ';background:' + meta.bg + ';border:1px solid ' + meta.color + '44">' + escHtml(meta.label) + '</span>'
                    +     '<span class="text-xs font-mono text-[#e2e8f8]">' + escHtml(fmtNum(ev.volume_before_ml, 1)) + ' &rarr; <b>' + escHtml(fmtNum(ev.volume_after_ml, 1)) + ' mL</b></span>'
                    +     (ev.delta_withdraw_ml > 0 ? '<span class="text-[11px] font-mono text-[#f97316]">-' + escHtml(fmtNum(ev.delta_withdraw_ml, 2)) + ' mL</span>' : '')
                    +     (ev.delta_add_ml > 0 ? '<span class="text-[11px] font-mono text-[#34d399]">+' + escHtml(fmtNum(ev.delta_add_ml, 2)) + ' mL ' + escHtml(ev.added_media_name || '') + '</span>' : '')
                    +     dilBadge
                    +   '</div>'
                    +   '<span class="text-[10px] font-mono text-[#6b7394]">t = ' + escHtml(fmtNum(ev.elapsed_hours, 2)) + ' s' + (ev.timestamp ? ' &bull; ' + escHtml(fmtTimestamp(ev.timestamp)) : '') + '</span>'
                    + '</div>'
                    + ((ev.purpose || ev.note)
                        ? '<div class="text-[11px] text-[#b0b8d0]">'
                            + (ev.purpose ? '<span class="text-[#4fdbc8] font-medium">' + escHtml(ev.purpose) + '</span>' : '')
                            + (ev.purpose && ev.note ? ' &mdash; ' : '')
                            + (ev.note ? escHtml(ev.note) : '')
                          + '</div>'
                        : '')
                    + (snapTags ? '<div class="flex flex-wrap gap-1.5 pt-1 border-t border-[#1e2d4a]/70">' + snapTags + '</div>' : '')
                    + '</div>';
            }).join('')
            : '<div class="text-xs text-[#6b7394] text-center py-6">Henüz ortam değişim olayı kaydedilmedi.</div>';

        return '<div class="flex flex-col gap-4">'
            + '<div class="grid grid-cols-1 sm:grid-cols-3 gap-3">'
            +   '<div class="glass-panel rounded-lg p-3 border border-[#1e2d4a]">'
            +     '<div class="text-[10px] font-bold uppercase text-[#6b7394]">Kümülatif Toplam Çekilen</div>'
            +     '<div class="text-base font-bold font-mono text-[#f97316] mt-1">' + escHtml(fmtNum(totalWithdrawn, 2)) + ' mL</div>'
            +   '</div>'
            +   '<div class="glass-panel rounded-lg p-3 border border-[#1e2d4a]">'
            +     '<div class="text-[10px] font-bold uppercase text-[#6b7394]">Toplam Eklenen Taze Besiyeri</div>'
            +     '<div class="text-base font-bold font-mono text-[#34d399] mt-1">' + escHtml(fmtNum(totalAdded, 2)) + ' mL</div>'
            +   '</div>'
            +   '<div class="glass-panel rounded-lg p-3 border border-[#1e2d4a]">'
            +     '<div class="text-[10px] font-bold uppercase text-[#6b7394]">Ortam Yenilenme Oranı</div>'
            +     '<div class="text-base font-bold font-mono text-[#4fdbc8] mt-1">%' + escHtml(fmtNum(renewalPct, 1)) + '</div>'
            +   '</div>'
            + '</div>'
            + '<div class="flex flex-col gap-2.5">' + timelineHtml + '</div>'
            + '</div>';
    }

    // ── Ana Panel Render & Event Bağlama ─────────────────────────────────────

    function renderErlenPanel() {
        const container = document.getElementById('duz-tab-erlenler');
        if (!container) return;

        fetchEnvanterSecenekleri(false);

        const sel = getSelectedErlen();
        if (sel && state.selectedId !== sel.id) state.selectedId = sel.id;

        let mainContent = '';
        if (sel) {
            let subTabHtml = '';
            if (state.activeSubTab === 'ortam') subTabHtml = buildOrtamSubTabHtml(sel);
            else if (state.activeSubTab === 'populasyon') subTabHtml = buildPopulasyonSubTabHtml(sel);
            else subTabHtml = buildGecmisSubTabHtml(sel);

            mainContent = buildEditFormHtml(sel)
                + buildHeroVisualAndConditionsHtml(sel)
                + buildSubTabsNavHtml(sel)
                + '<div>' + subTabHtml + '</div>';
        } else {
            mainContent = '<div class="glass-panel rounded-lg p-8 border border-[#1e2d4a] text-center flex flex-col items-center gap-3">'
                + '<span class="material-symbols-outlined text-5xl text-[#4fdbc8]/70">science</span>'
                + '<div class="text-sm font-bold text-[#e2e8f8]">Bu deneyde henüz sıvı besiyeri erleni yok</div>'
                + '<div class="text-xs text-[#6b7394] max-w-md">Konik Erlenmeyer kültürlerinizi, homojen besiyeri bileşimini, çekim/tamamlama seyrelmelerini ve büyüme kinetiğini (OD600, CFU/mL, &mu;, t<sub>d</sub>) buradan takip edebilirsiniz.</div>'
                + '<button type="button" data-erlen-toggle-create="1" class="px-4 py-2 rounded text-xs font-bold bg-[#4fdbc8] text-[#0a2a26] hover:bg-[#3bc2af] mt-1">+ İlk Erleni Oluştur</button>'
                + '</div>';
        }

        container.innerHTML = '<div id="erlen-status-banner" class="hidden"></div>'
            + buildSelectorStripHtml()
            + buildCreateFormHtml()
            + mainContent;

        renderBannerDom();
        bindPanelEvents(container, sel);

        if (sel && isErlenTabVisible()) {
            startFlaskAnimation();
            if (state.activeSubTab === 'populasyon') {
                const growthCanvas = document.getElementById('erlen-growth-canvas');
                if (growthCanvas) {
                    drawGrowthCurveCanvas(growthCanvas, sel);
                    bindGrowthCanvasHover(growthCanvas, sel);
                }
                updatePopPreview();
            } else if (state.activeSubTab === 'ortam') {
                updateWithdrawPreview();
                updateAddPreview();
            }
        } else {
            stopFlaskAnimation();
        }
    }

    function bindGrowthCanvasHover(canvas, erlen) {
        canvas.addEventListener('mousemove', function (ev) {
            const rect = canvas.getBoundingClientRect();
            const mx = ev.clientX - rect.left;
            const my = ev.clientY - rect.top;
            let bestIdx = -1;
            let bestDist = 24;
            state.chartPoints.forEach(function (pt, idx) {
                const d = Math.hypot(pt.px - mx, pt.py - my);
                if (d < bestDist) {
                    bestDist = d;
                    bestIdx = idx;
                }
            });
            if (bestIdx !== state.chartHoverIdx) {
                state.chartHoverIdx = bestIdx;
                drawGrowthCurveCanvas(canvas, erlen);
            }
        });
        canvas.addEventListener('mouseleave', function () {
            if (state.chartHoverIdx !== -1) {
                state.chartHoverIdx = -1;
                drawGrowthCurveCanvas(canvas, erlen);
            }
        });
    }

    function bindPanelEvents(container, erlen) {
        // Erlen seçici butonları
        container.querySelectorAll('button[data-erlen-select]').forEach(function (btn) {
            btn.addEventListener('click', function () {
                const id = btn.getAttribute('data-erlen-select');
                if (id && id !== state.selectedId) {
                    state.selectedId = id;
                    state.showEditForm = false;
                    state.editingPopId = null;
                    state.chartHoverIdx = -1;
                    renderErlenPanel();
                }
            });
        });

        // Yeni erlen aç/kapat
        container.querySelectorAll('button[data-erlen-toggle-create]').forEach(function (btn) {
            btn.addEventListener('click', function () {
                state.showCreateForm = !state.showCreateForm;
                if (state.showCreateForm) {
                    state.showEditForm = false;
                    fetchEnvanterSecenekleri(false);
                }
                renderErlenPanel();
            });
        });
        container.querySelectorAll('button[data-erlen-close-create]').forEach(function (btn) {
            btn.addEventListener('click', function () {
                state.showCreateForm = false;
                renderErlenPanel();
            });
        });
        container.querySelectorAll('button[data-create-cap-preset]').forEach(function (btn) {
            btn.addEventListener('click', function () {
                const cap = Number(btn.getAttribute('data-create-cap-preset')) || 250;
                const capInp = document.getElementById('erlen-new-cap');
                const initInp = document.getElementById('erlen-new-init');
                if (capInp) capInp.value = String(cap);
                if (initInp) initInp.value = String(Math.round(cap * 0.4));
            });
        });
        const submitCreateBtn = container.querySelector('button[data-erlen-submit-create]');
        if (submitCreateBtn) {
            submitCreateBtn.addEventListener('click', submitCreateErlen);
        }

        // Erlen düzenle aç/kapat/kaydet & sil
        const toggleEditBtn = container.querySelector('button[data-erlen-toggle-edit]');
        if (toggleEditBtn) {
            toggleEditBtn.addEventListener('click', function () {
                state.showEditForm = !state.showEditForm;
                if (state.showEditForm) state.showCreateForm = false;
                renderErlenPanel();
            });
        }
        container.querySelectorAll('button[data-erlen-close-edit]').forEach(function (btn) {
            btn.addEventListener('click', function () {
                state.showEditForm = false;
                renderErlenPanel();
            });
        });
        const submitEditBtn = container.querySelector('button[data-erlen-submit-edit]');
        if (submitEditBtn && erlen) {
            submitEditBtn.addEventListener('click', function () { submitEditErlen(erlen); });
        }
        const deleteBtn = container.querySelector('button[data-erlen-delete]');
        if (deleteBtn && erlen) {
            deleteBtn.addEventListener('click', function () { confirmDeleteErlen(erlen); });
        }

        // Koşullar & Kapasite önayarları
        container.querySelectorAll('button[data-cond-cap-preset]').forEach(function (btn) {
            btn.addEventListener('click', function () {
                const capInp = document.getElementById('erlen-cond-cap');
                if (capInp) capInp.value = btn.getAttribute('data-cond-cap-preset');
            });
        });
        const rpmRange = document.getElementById('erlen-cond-rpm-range');
        const rpmNum = document.getElementById('erlen-cond-rpm');
        const rpmLbl = document.getElementById('erlen-cond-rpm-lbl');
        if (rpmRange && rpmNum) {
            rpmRange.addEventListener('input', function () {
                rpmNum.value = rpmRange.value;
                if (rpmLbl) rpmLbl.textContent = rpmRange.value;
                if (erlen) erlen.shaking_rpm = Number(rpmRange.value) || 0;
            });
            rpmNum.addEventListener('input', function () {
                const v = Math.max(0, Math.round(parseNum(rpmNum.value, 0)));
                rpmRange.value = String(Math.min(400, v));
                if (rpmLbl) rpmLbl.textContent = String(v);
                if (erlen) erlen.shaking_rpm = v;
            });
        }
        const saveCondBtn = container.querySelector('button[data-erlen-save-cond]');
        if (saveCondBtn && erlen) {
            saveCondBtn.addEventListener('click', function () { submitSaveConditions(erlen); });
        }

        // Alt sekme geçişi
        container.querySelectorAll('button[data-erlen-subtab]').forEach(function (btn) {
            btn.addEventListener('click', function () {
                state.activeSubTab = btn.getAttribute('data-erlen-subtab') || 'ortam';
                state.chartHoverIdx = -1;
                renderErlenPanel();
            });
        });

        // 3 kaynaklı besiyeri seçicileri
        bindSourcePickerEvents(container, onAnySourceChanged);

        // Alt sekme 1: Çekim & Besiyeri Ekleme
        const wInput = document.getElementById('erlen-withdraw-ml');
        if (wInput) wInput.addEventListener('input', updateWithdrawPreview);
        container.querySelectorAll('button[data-withdraw-pct]').forEach(function (btn) {
            btn.addEventListener('click', function () {
                if (!erlen || !wInput) return;
                const pct = Number(btn.getAttribute('data-withdraw-pct')) || 0;
                const vol = totalVolumeOf(erlen);
                wInput.value = fmtNum((vol * pct) / 100, 2);
                updateWithdrawPreview();
            });
        });
        const autoChk = document.getElementById('erlen-withdraw-auto');
        if (autoChk) {
            autoChk.addEventListener('change', function () {
                state.withdrawAutoReplenish = Boolean(autoChk.checked);
                const wrap = document.getElementById('erlen-replenish-source-wrap');
                if (wrap) wrap.classList.toggle('hidden', !state.withdrawAutoReplenish);
                const lbl = document.getElementById('erlen-withdraw-btn-label');
                if (lbl) lbl.textContent = state.withdrawAutoReplenish ? 'Çek ve Otomatik Tamamla' : 'Homojen Çekimi Uygula';
                updateWithdrawPreview();
            });
        }
        const submitWithdrawBtn = container.querySelector('button[data-erlen-submit-withdraw]');
        if (submitWithdrawBtn && erlen) {
            submitWithdrawBtn.addEventListener('click', function () { submitWithdraw(erlen); });
        }

        container.querySelectorAll('button[data-erlen-addmode]').forEach(function (btn) {
            btn.addEventListener('click', function () {
                state.addMode = btn.getAttribute('data-erlen-addmode') === 'topup' ? 'topup' : 'add';
                renderErlenPanel();
            });
        });
        const addInp = document.getElementById('erlen-add-amount');
        if (addInp) addInp.addEventListener('input', updateAddPreview);
        container.querySelectorAll('button[data-add-quick-target]').forEach(function (btn) {
            btn.addEventListener('click', function () {
                if (addInp) {
                    addInp.value = btn.getAttribute('data-add-quick-target') || '';
                    updateAddPreview();
                }
            });
        });
        container.querySelectorAll('button[data-add-quick-delta]').forEach(function (btn) {
            btn.addEventListener('click', function () {
                if (addInp) {
                    addInp.value = btn.getAttribute('data-add-quick-delta') || '';
                    updateAddPreview();
                }
            });
        });
        const submitAddBtn = container.querySelector('button[data-erlen-submit-add]');
        if (submitAddBtn && erlen) {
            submitAddBtn.addEventListener('click', function () { submitAddMedia(erlen); });
        }

        // Alt sekme 2: Popülasyon
        container.querySelectorAll('button[data-chart-axis]').forEach(function (btn) {
            btn.addEventListener('click', function () {
                state.chartAxisMode = btn.getAttribute('data-chart-axis') === 'OD600' ? 'OD600' : 'LOG10';
                state.chartHoverIdx = -1;
                renderErlenPanel();
            });
        });
        const popFmtSel = document.getElementById('erlen-pop-format');
        if (popFmtSel) {
            popFmtSel.addEventListener('change', function () {
                const isSci = popFmtSel.value === 'CFU_ML' || popFmtSel.value === 'CELLS_ML';
                const rawWrap = document.getElementById('erlen-pop-raw-wrap');
                const sciWrap = document.getElementById('erlen-pop-sci-wrap');
                if (rawWrap) rawWrap.classList.toggle('hidden', isSci);
                if (sciWrap) sciWrap.classList.toggle('hidden', !isSci);
                updatePopPreview();
            });
        }
        ['erlen-pop-raw', 'erlen-pop-mantissa', 'erlen-pop-exponent'].forEach(function (id) {
            const el = document.getElementById(id);
            if (el) el.addEventListener('input', updatePopPreview);
        });
        const cancelPopEdit = container.querySelector('button[data-pop-cancel-edit]');
        if (cancelPopEdit) {
            cancelPopEdit.addEventListener('click', function () {
                state.editingPopId = null;
                renderErlenPanel();
            });
        }
        const submitPopBtn = container.querySelector('button[data-erlen-submit-pop]');
        if (submitPopBtn && erlen) {
            submitPopBtn.addEventListener('click', function () { submitSavePopulation(erlen); });
        }
        container.querySelectorAll('button[data-pop-edit]').forEach(function (btn) {
            btn.addEventListener('click', function () {
                state.editingPopId = btn.getAttribute('data-pop-edit') || null;
                renderErlenPanel();
            });
        });
        container.querySelectorAll('button[data-pop-delete]').forEach(function (btn) {
            btn.addEventListener('click', function () {
                const rid = btn.getAttribute('data-pop-delete');
                if (rid && erlen) confirmDeletePopulation(erlen, rid);
            });
        });
    }

    // ── Backend Mutasyon Aksiyonları ─────────────────────────────────────────

    function submitCreateErlen() {
        if (state.busy) return;
        const cap = parseNum((document.getElementById('erlen-new-cap') || {}).value, 0);
        const initVol = parseNum((document.getElementById('erlen-new-init') || {}).value, 0);
        if (cap <= 0) { setBanner('error', 'Kapasite 0\'dan büyük olmalıdır.'); return; }
        if (initVol < 0 || initVol > cap + 1e-6) { setBanner('error', 'Başlangıç hacmi 0 ile kapasite arasında olmalıdır.'); return; }

        const src = resolveMediaSource('create');
        if (initVol > 0 && !src.media_name) {
            setBanner('error', 'Başlangıç hacmi için bir besiyeri seçin veya özel ad yazın.');
            return;
        }
        const payload = {
            code: String((document.getElementById('erlen-new-code') || {}).value || '').trim(),
            label: String((document.getElementById('erlen-new-label') || {}).value || '').trim(),
            organism_name: String((document.getElementById('erlen-new-org') || {}).value || '').trim(),
            status: String((document.getElementById('erlen-new-status') || {}).value || 'INCUBATING'),
            capacity_ml: cap,
            initial_volume_ml: initVol,
            temperature_c: parseNum((document.getElementById('erlen-new-temp') || {}).value, 37.0),
            shaking_rpm: Math.max(0, Math.round(parseNum((document.getElementById('erlen-new-rpm') || {}).value, 180))),
            media_name: src.media_name,
            color_hex: src.color_hex,
            inventory_id: src.inventory_id,
            notes: String((document.getElementById('erlen-new-notes') || {}).value || '').trim()
        };

        state.busy = true;
        callSlot('erlen_ekle', [getActivePid(), state.deneyId, JSON.stringify(payload)])
            .then(function (res) {
                state.busy = false;
                if (handleMutationResponse(res, 'Yeni erlen oluşturuldu.')) {
                    state.showCreateForm = false;
                    renderErlenPanel();
                }
            })
            .catch(function (err) {
                state.busy = false;
                setBanner('error', err.message || 'Erlen oluşturulamadı.');
            });
    }

    function submitEditErlen(erlen) {
        if (state.busy || !erlen) return;
        const target = parseNum((document.getElementById('erlen-edit-target') || {}).value, NaN);
        const odFactor = parseNum((document.getElementById('erlen-edit-odfactor') || {}).value, NaN);
        const payload = {
            code: String((document.getElementById('erlen-edit-code') || {}).value || '').trim(),
            label: String((document.getElementById('erlen-edit-label') || {}).value || '').trim(),
            organism_name: String((document.getElementById('erlen-edit-org') || {}).value || '').trim(),
            status: String((document.getElementById('erlen-edit-status') || {}).value || erlen.status),
            notes: String((document.getElementById('erlen-edit-notes') || {}).value || '').trim()
        };
        if (Number.isFinite(target) && target > 0) payload.target_working_volume_ml = target;
        if (Number.isFinite(odFactor) && odFactor > 0) payload.od_to_cfu_factor = odFactor;

        state.busy = true;
        callSlot('erlen_guncelle', [getActivePid(), state.deneyId, erlen.id, JSON.stringify(payload)])
            .then(function (res) {
                state.busy = false;
                if (handleMutationResponse(res, 'Erlen bilgileri güncellendi.', erlen.id)) {
                    state.showEditForm = false;
                    renderErlenPanel();
                }
            })
            .catch(function (err) {
                state.busy = false;
                setBanner('error', err.message || 'Erlen güncellenemedi.');
            });
    }

    function submitSaveConditions(erlen) {
        if (state.busy || !erlen) return;
        const cap = parseNum((document.getElementById('erlen-cond-cap') || {}).value, 0);
        const rpm = Math.max(0, Math.round(parseNum((document.getElementById('erlen-cond-rpm') || {}).value, 0)));
        const temp = parseNum((document.getElementById('erlen-cond-temp') || {}).value, 37.0);
        const st = String((document.getElementById('erlen-cond-status') || {}).value || erlen.status);

        if (cap <= 0) { setBanner('error', 'Kapasite 0\'dan büyük olmalıdır.'); return; }
        const vol = totalVolumeOf(erlen);
        if (cap + 1e-6 < vol) {
            setBanner('error', 'Kapasite (' + fmtNum(cap, 1) + ' mL) mevcut sıvı hacminden (' + fmtNum(vol, 1) + ' mL) küçük olamaz.');
            return;
        }
        const payload = {
            capacity_ml: cap,
            shaking_rpm: rpm,
            temperature_c: temp,
            status: st
        };
        state.busy = true;
        callSlot('erlen_guncelle', [getActivePid(), state.deneyId, erlen.id, JSON.stringify(payload)])
            .then(function (res) {
                state.busy = false;
                handleMutationResponse(res, 'Kapasite ve inkübasyon koşulları kaydedildi.', erlen.id);
            })
            .catch(function (err) {
                state.busy = false;
                setBanner('error', err.message || 'Koşullar kaydedilemedi.');
            });
    }

    function confirmDeleteErlen(erlen) {
        if (!erlen || state.busy) return;
        const runDelete = function () {
            state.busy = true;
            callSlot('erlen_sil', [getActivePid(), state.deneyId, erlen.id])
                .then(function (res) {
                    state.busy = false;
                    state.showEditForm = false;
                    state.editingPopId = null;
                    handleMutationResponse(res, (erlen.code || 'Erlen') + ' silindi.');
                })
                .catch(function (err) {
                    state.busy = false;
                    setBanner('error', err.message || 'Erlen silinemedi.');
                });
        };
        if (typeof window.showCustomConfirm === 'function') {
            window.showCustomConfirm(
                'Erleni Sil',
                "'" + escHtml(erlen.code + (erlen.label ? ' — ' + erlen.label : '')) + "' erleni ve tüm geçmişi silinsin mi?",
                function (ok) { if (ok) runDelete(); }
            );
        } else {
            runDelete();
        }
    }

    function submitWithdraw(erlen) {
        if (state.busy || !erlen) return;
        const w = parseNum((document.getElementById('erlen-withdraw-ml') || {}).value, 0);
        const total = totalVolumeOf(erlen);
        if (w <= 0) { setBanner('error', 'Çekim hacmi 0\'dan büyük olmalıdır.'); return; }
        if (w > total + 1e-6) { setBanner('error', 'Çekim hacmi mevcut sıvı hacmini aşamaz.'); return; }

        const autoRep = Boolean(state.withdrawAutoReplenish);
        let mediaName = '';
        let colorHex = '#38BDF8';
        let invId = null;
        if (autoRep) {
            const src = resolveMediaSource('replenish');
            if (!src.media_name) {
                setBanner('error', 'Otomatik tamamlama için bir besiyeri seçin veya özel ad girin.');
                return;
            }
            mediaName = src.media_name;
            colorHex = src.color_hex;
            invId = src.inventory_id;
        }
        const hoursRaw = String((document.getElementById('erlen-withdraw-hours') || {}).value || '').trim();
        const payload = {
            withdraw_ml: w,
            purpose: String((document.getElementById('erlen-withdraw-purpose') || {}).value || ''),
            auto_replenish: autoRep,
            media_name: mediaName,
            color_hex: colorHex,
            inventory_id: invId,
            add_estimated_pop: Boolean((document.getElementById('erlen-withdraw-estpop') || {}).checked),
            elapsed_hours: hoursRaw !== '' ? parseNum(hoursRaw, null) : null,
            note: String((document.getElementById('erlen-withdraw-note') || {}).value || '').trim()
        };

        state.busy = true;
        callSlot('erlen_cekim_ve_tamamla', [getActivePid(), state.deneyId, erlen.id, JSON.stringify(payload)])
            .then(function (res) {
                state.busy = false;
                handleMutationResponse(
                    res,
                    autoRep
                        ? (fmtNum(w, 2) + ' mL çekildi ve ' + mediaName + ' ile tamamlandı.')
                        : (fmtNum(w, 2) + ' mL homojen çekim kaydedildi.'),
                    erlen.id
                );
            })
            .catch(function (err) {
                state.busy = false;
                setBanner('error', err.message || 'Çekim işlemi başarısız.');
            });
    }

    function submitAddMedia(erlen) {
        if (state.busy || !erlen) return;
        const amountOrTarget = parseNum((document.getElementById('erlen-add-amount') || {}).value, 0);
        const isTopUp = state.addMode === 'topup';
        if (amountOrTarget <= 0) {
            setBanner('error', isTopUp ? 'Hedef hacim 0\'dan büyük olmalıdır.' : 'Eklenecek hacim 0\'dan büyük olmalıdır.');
            return;
        }
        const src = resolveMediaSource('add');
        if (!src.media_name) {
            setBanner('error', 'Eklenecek besiyeri için hazır, özel metin veya envanter kaynağı seçin.');
            return;
        }
        const hoursRaw = String((document.getElementById('erlen-add-hours') || {}).value || '').trim();
        const payload = {
            media_name: src.media_name,
            color_hex: src.color_hex,
            inventory_id: src.inventory_id,
            amount_or_target_ml: amountOrTarget,
            is_top_up: isTopUp,
            add_estimated_pop: Boolean((document.getElementById('erlen-add-estpop') || {}).checked),
            elapsed_hours: hoursRaw !== '' ? parseNum(hoursRaw, null) : null,
            note: String((document.getElementById('erlen-add-note') || {}).value || '').trim()
        };

        state.busy = true;
        callSlot('erlen_besiyeri_ekle', [getActivePid(), state.deneyId, erlen.id, JSON.stringify(payload)])
            .then(function (res) {
                state.busy = false;
                handleMutationResponse(
                    res,
                    isTopUp
                        ? ('Erlen ' + fmtNum(amountOrTarget, 1) + ' mL hedef hacmine tamamlandı.')
                        : ('+' + fmtNum(amountOrTarget, 2) + ' mL ' + src.media_name + ' eklendi.'),
                    erlen.id
                );
            })
            .catch(function (err) {
                state.busy = false;
                setBanner('error', err.message || 'Besiyeri ekleme başarısız.');
            });
    }

    function submitSavePopulation(erlen) {
        if (state.busy || !erlen) return;
        const fmt = String((document.getElementById('erlen-pop-format') || {}).value || 'OD600');
        const isSci = fmt === 'CFU_ML' || fmt === 'CELLS_ML';
        let rawValue = 0;
        let mantissa = null;
        let exponent = null;

        if (isSci) {
            mantissa = parseNum((document.getElementById('erlen-pop-mantissa') || {}).value, NaN);
            exponent = parseNum((document.getElementById('erlen-pop-exponent') || {}).value, NaN);
            if (!Number.isFinite(mantissa) || !Number.isFinite(exponent) || mantissa < 0) {
                setBanner('error', 'Geçerli bilimsel değer (a × 10^b) girin.');
                return;
            }
            exponent = clamp(Math.round(exponent), -30, 30);
            rawValue = mantissa * Math.pow(10, exponent);
        } else {
            rawValue = parseNum((document.getElementById('erlen-pop-raw') || {}).value, NaN);
            if (!Number.isFinite(rawValue) || (fmt !== 'LOG10_CFU' && rawValue < 0)) {
                setBanner('error', 'Geçerli bir ölçüm değeri girin.');
                return;
            }
        }
        const hoursRaw = String((document.getElementById('erlen-pop-hours') || {}).value || '').trim();
        const payload = {
            format: fmt,
            raw_value: rawValue,
            mantissa: mantissa,
            exponent: exponent,
            elapsed_hours: hoursRaw !== '' ? parseNum(hoursRaw, null) : null,
            note: String((document.getElementById('erlen-pop-note') || {}).value || '').trim()
        };
        if (state.editingPopId) payload.record_id = state.editingPopId;

        state.busy = true;
        callSlot('erlen_populasyon_kaydet', [getActivePid(), state.deneyId, erlen.id, JSON.stringify(payload)])
            .then(function (res) {
                state.busy = false;
                const wasEdit = Boolean(state.editingPopId);
                state.editingPopId = null;
                handleMutationResponse(res, wasEdit ? 'Popülasyon kaydı güncellendi.' : 'Popülasyon ölçümü kaydedildi.', erlen.id);
            })
            .catch(function (err) {
                state.busy = false;
                setBanner('error', err.message || 'Popülasyon kaydı başarısız.');
            });
    }

    function confirmDeletePopulation(erlen, recordId) {
        if (!erlen || !recordId || state.busy) return;
        const runDelete = function () {
            state.busy = true;
            callSlot('erlen_populasyon_sil', [getActivePid(), state.deneyId, erlen.id, recordId])
                .then(function (res) {
                    state.busy = false;
                    if (state.editingPopId === recordId) state.editingPopId = null;
                    handleMutationResponse(res, 'Popülasyon kaydı silindi.', erlen.id);
                })
                .catch(function (err) {
                    state.busy = false;
                    setBanner('error', err.message || 'Popülasyon kaydı silinemedi.');
                });
        };
        if (typeof window.showCustomConfirm === 'function') {
            window.showCustomConfirm('Ölçümü Sil', 'Bu popülasyon ölçüm kaydı kalıcı olarak silinsin mi?', function (ok) {
                if (ok) runDelete();
            });
        } else {
            runDelete();
        }
    }

    // ── Dışa Açık API (deneyler.js entegrasyonu) ─────────────────────────────

    window.erlenSetContext = function (deneyData, erlenler) {
        const d = (deneyData && typeof deneyData === 'object') ? deneyData : {};
        const nextDeneyId = String(d.id || d.ad || '');
        const changedExp = nextDeneyId !== state.deneyId;
        state.deneyId = nextDeneyId;
        state.deneyAd = String(d.ad || '');
        state.erlenler = Array.isArray(erlenler) ? erlenler : [];
        if (changedExp) {
            state.selectedId = state.erlenler.length ? state.erlenler[0].id : null;
            state.showCreateForm = false;
            state.showEditForm = false;
            state.editingPopId = null;
            state.banner = null;
            state.anim.flaskId = null;
        } else if (!state.erlenler.some(function (e) { return e && String(e.id) === String(state.selectedId); })) {
            state.selectedId = state.erlenler.length ? state.erlenler[0].id : null;
        }
        if (isErlenTabVisible()) {
            renderErlenPanel();
        }
    };

    window.erlenRenderPanel = function () {
        renderErlenPanel();
    };

    window.erlenStopAnimation = function () {
        stopFlaskAnimation();
    };

    window.addEventListener('resize', function () {
        if (!isErlenTabVisible()) return;
        const sel = getSelectedErlen();
        if (!sel) return;
        if (state.activeSubTab === 'populasyon') {
            const growthCanvas = document.getElementById('erlen-growth-canvas');
            if (growthCanvas) drawGrowthCurveCanvas(growthCanvas, sel);
        }
    });
})();
