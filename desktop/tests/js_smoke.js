'use strict';

const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');

const KOK = path.resolve(__dirname, '..');
const JS_DIZIN = path.join(KOK, 'ui', 'js');

const belgeEl = () => ({
    style: {},
    classList: { add() {}, remove() {}, contains() { return true; }, toggle() {} },
    innerHTML: '',
    innerText: '',
    value: '',
    className: '',
    checked: false,
    appendChild() {},
    removeChild() {},
    setAttribute() {},
    getAttribute() { return null; },
    addEventListener() {},
    removeEventListener() {},
    querySelector() { return null; },
    querySelectorAll() { return []; },
    focus() {},
    click() {},
    remove() {},
    dataset: {},
});

const sanal = {};
sanal.console = console;
sanal.__gercekST = setTimeout;
sanal.__gercekCT = clearTimeout;
sanal.setTimeout = () => 0;
sanal.setInterval = () => 0;
sanal.clearTimeout = () => {};
sanal.clearInterval = () => {};
sanal.requestAnimationFrame = () => 0;
sanal.cancelAnimationFrame = () => {};
sanal.addEventListener = () => {};
sanal.removeEventListener = () => {};
sanal.dispatchEvent = () => true;
sanal.localStorage = {
    getItem() { return null; },
    setItem() {},
    removeItem() {},
    clear() {},
};
sanal.sessionStorage = sanal.localStorage;
sanal.location = { href: 'http://localhost/', origin: 'http://localhost', hash: '', search: '', pathname: '/', reload() {} };
sanal.navigator = { userAgent: 'node-smoke', language: 'tr', clipboard: { writeText: async () => {} } };
sanal.document = {
    addEventListener() {},
    removeEventListener() {},
    getElementById() { return null; },
    querySelector() { return null; },
    querySelectorAll() { return []; },
    createElement() { return belgeEl(); },
    createTextNode() { return { data: '' }; },
    createDocumentFragment() { return belgeEl(); },
    body: belgeEl(),
    documentElement: belgeEl(),
    head: belgeEl(),
    title: '',
    readyState: 'complete',
    write() {},
};
sanal.window = sanal;
sanal.self = sanal;
sanal.top = sanal;
sanal.parent = sanal;
sanal.qt = { webChannelTransport: {} };
sanal.QWebChannel = class QWebChannel {
    constructor(_transport, hazirla) {
        const sinyal = { connect() {}, disconnect() {} };
        hazirla({
            objects: {
                backend: {
                    update_data: sinyal,
                    add_chat_message: sinyal,
                    request_data() {},
                    open_project_detail() {},
                },
            },
        });
    }
};

const baglam = vm.createContext(sanal);
const yuklemeHatalari = [];

['core.js', 'yapilacaklar.js', 'deneyler.js', 'prosedurler.js', 'lab-defteri.js', 'envanter.js', 'modals.js'].forEach((dosya) => {
    const yol = path.join(JS_DIZIN, dosya);
    try {
        vm.runInContext(fs.readFileSync(yol, 'utf8'), baglam, { filename: yol });
    } catch (hata) {
        yuklemeHatalari.push(dosya + ': ' + hata.message);
    }
});

const ciktisi = vm.runInContext(
    `(async function () {
        const sonuc = { yukleme_hatalari: ${JSON.stringify(yuklemeHatalari)} };
        const dene = (anahtar, fn) => {
            try { sonuc[anahtar] = { deger: fn() }; }
            catch (hata) { sonuc[anahtar] = { hata: String(hata && hata.message ? hata.message : hata) }; }
        };
        const deneAsync = async (anahtar, fn) => {
            try { sonuc[anahtar] = { deger: await fn() }; }
            catch (hata) { sonuc[anahtar] = { hata: String(hata && hata.message ? hata.message : hata) }; }
        };
        dene('esc', () => esc('<img src=x onerror=alert(1)>'));
        dene('ad_liste_temizle', () => adListeTemizle(['Doç. Dr. Cem', 'Cem', 'Öğrenci Bertan yurteri']));
        dene('ad_temiz_ad', () => adTemizAd('Öğrenci Bertan yurteri'));
        dene('ad_unvan_prefix_uzunluk', () => AD_UNVAN_PREFIX.length);
        dene('den_temiz_ad_typeof', () => typeof denTemizAd);
        dene('yap_normalize_liste', () => {
            window.currentProjectData = {
                user_profile: { name: 'Test User' },
                active_project: { atanabilir_kisiler: ['Cemre'] },
            };
            return yapNormalizeListe(['Öğrenci Test User', 'Dr. Veli Kaya', 'test USER', 'Cemre']);
        });
        await deneAsync('pros_arama', async () => {
            window.currentProjectData = {
                active_project: {
                    prosedurler: [{ ad: 'Sterilizasyon' }, { ad: 'Dezenfeksiyon' }],
                },
            };
            const uzunluk = prosAktifProsedurler().length;
            prosCtxAd = 'Dezenfeksiyon';
            const bulunan = prosCtxNesneBul();
            prosCtxAd = 'Dezenfekson';
            const yanlis = prosCtxNesneBul();
            prosCtxAd = '';
            const bosAd = prosCtxNesneBul();
            window.currentProjectData = { active_project: {} };
            const alanYok = prosAktifProsedurler();
            window.currentProjectData = null;
            const veriYok = prosAktifProsedurler();
            return {
                uzunluk: uzunluk,
                bulunan_ad: bulunan ? bulunan.ad : null,
                yanlis_bulundu: yanlis !== null,
                bos_ad_null: bosAd === null,
                alan_yok_bos: alanYok.length === 0,
                veri_yok_bos: veriYok.length === 0,
            };
        });
        await deneAsync('kopya_akisi', async () => {
            let kopyaCagri = 0;
            let listeCagri = 0;
            window.pyBackend = {
                copy_prosedur_html: function (payload, cevap) {
                    kopyaCagri += 1;
                    cevap(JSON.stringify({ ok: true, eklenen: [], atlanan: [], toplam: 0 }));
                },
                kopyalanabilir_projeler: function (cevap) {
                    listeCagri += 1;
                    cevap(JSON.stringify({ projeler: [] }));
                },
            };
            prosCtxAd = '';
            await kopyaOnayla();
            const bosSecimde = kopyaCagri;
            await kopyaModalAc('Sterilizasyon');
            const modalSonrasi = prosCtxAd;
            const modalListeCagrisi = listeCagri;
            await kopyaModalAc(undefined);
            const undefinedSonrasi = prosCtxAd;
            return {
                bos_secimde_kopya_cagrisi: bosSecimde,
                modal_sonrasi_ad: modalSonrasi,
                modal_liste_cagrisi: modalListeCagrisi,
                undefined_sonrasi_ad: undefinedSonrasi,
            };
        });
        dene('kopya_bulut_rozeti', () => ({
            paylasildi_true: kopyaBulutRozetiVar({ paylasildi: true }) === true,
            paylasildi_false: kopyaBulutRozetiVar({ paylasildi: false }) === false,
            bos_nesne: kopyaBulutRozetiVar({}) === false,
            null_kayit: kopyaBulutRozetiVar(null) === false,
            undefined_kayit: kopyaBulutRozetiVar(undefined) === false,
        }));
        dene('prosctx_koprusu', () => {
            window.prosCtxAd = 'Yeni Ad';
            const okunan = prosCtx.ad;
            return {
                yazilan: 'Yeni Ad',
                okunan: okunan,
                pencere_esit: window.prosCtxAd === okunan,
            };
        });
        dene('pros_context_menu_dom_usu', () => {
            const nesne = { ad: 'Yeni Ad' };
            window.currentProjectData = { active_project: { prosedurler: [nesne] } };
            const ev = {
                type: 'contextmenu',
                pageX: 12,
                pageY: 34,
                preventDefault() {},
                stopPropagation() {},
            };
            try {
                showProsedurContextMenu(ev, nesne, 0);
            } catch (hata) {
                return {
                    calisti: false,
                    hata: String(hata && hata.message ? hata.message : hata),
                };
            }
            prosCtx.nesne = null;
            const adIleBulunan = prosCtxNesneBul();
            return {
                calisti: true,
                prosctx_ad: window.prosCtxAd,
                ad_ile_bulundu: adIleBulunan === nesne,
                indeks: prosCtx.indeks,
            };
        });
        const zenginEl = function (etiket) {
            const cocuk = [];
            const sinif = new Set();
            const ozellik = new Map();
            const el = {
                tag: etiket || 'div',
                style: {},
                dataset: {},
                children: cocuk,
                innerText: '',
                value: '',
                checked: false,
                tabIndex: undefined,
                type: undefined,
                toggleKayit: [],
                appendChild: function (c) { cocuk.push(c); return c; },
                removeChild: function (c) {
                    const i = cocuk.indexOf(c);
                    if (i >= 0) cocuk.splice(i, 1);
                    return c;
                },
                setAttribute: function (k, v) { ozellik.set(k, String(v)); },
                getAttribute: function (k) { return ozellik.has(k) ? ozellik.get(k) : null; },
                removeAttribute: function (k) { ozellik.delete(k); },
                addEventListener: function () {},
                removeEventListener: function () {},
                querySelector: function () { return null; },
                querySelectorAll: function () { return []; },
                focus: function () {},
                click: function () {},
                remove: function () {},
                contains: function () { return false; },
                closest: function () { return null; },
                matches: function () { return false; },
            };
            let metin = '';
            Object.defineProperty(el, 'textContent', {
                configurable: true,
                enumerable: true,
                get: function () { return metin; },
                set: function (v) { metin = String(v); cocuk.length = 0; },
            });
            Object.defineProperty(el, 'innerHTML', {
                configurable: true,
                enumerable: true,
                get: function () { return metin; },
                set: function (v) { metin = String(v); cocuk.length = 0; },
            });
            Object.defineProperty(el, 'className', {
                configurable: true,
                enumerable: true,
                get: function () { return Array.from(sinif).join(' '); },
                set: function (v) {
                    sinif.clear();
                    String(v).split(/\s+/).forEach(function (t) { if (t) sinif.add(t); });
                },
            });
            el.classList = {
                add: function () {
                    for (let i = 0; i < arguments.length; i++) sinif.add(arguments[i]);
                },
                remove: function () {
                    for (let i = 0; i < arguments.length; i++) sinif.delete(arguments[i]);
                },
                contains: function (ad) { return sinif.has(ad); },
                toggle: function (ad, zorla) {
                    const mevcut = sinif.has(ad);
                    const yeni = (zorla === undefined) ? !mevcut : !!zorla;
                    if (yeni) { sinif.add(ad); } else { sinif.delete(ad); }
                    el.toggleKayit.push({ ad: ad, deger: yeni });
                    return yeni;
                },
            };
            return el;
        };

        const guideKur = function () {
            const eskiYarat = document.createElement;
            const eskiBul = document.getElementById;
            const liste = zenginEl('div');
            const detay = zenginEl('div');
            detay.yazim = 0;
            detay.sonHtml = '';
            Object.defineProperty(detay, 'innerHTML', {
                configurable: true,
                enumerable: true,
                get: function () { return detay.sonHtml; },
                set: function (v) { detay.sonHtml = String(v); detay.yazim += 1; },
            });
            document.createElement = function (etiket) { return zenginEl(etiket); };
            document.getElementById = function (id) {
                if (id === 'guide-list') return liste;
                if (id === 'guide-detail') return detay;
                return null;
            };
            return {
                liste: liste,
                detay: detay,
                geriAl: function () {
                    document.createElement = eskiYarat;
                    document.getElementById = eskiBul;
                },
            };
        };

        await deneAsync('debounce', async () => {
            const eskiST = window.setTimeout;
            const eskiCT = window.clearTimeout;
            window.setTimeout = window.__gercekST;
            window.clearTimeout = window.__gercekCT;
            try {
                let cagri = 0;
                let sonArgumanlar = null;
                let sonBu = null;
                const fn = function (a, b) {
                    cagri += 1;
                    sonArgumanlar = [a, b];
                    sonBu = this;
                };
                const gecikmeli = debounce(fn, 20);
                const ctx = { ad: 'ctx' };
                gecikmeli.call(ctx, 'a', 1);
                gecikmeli.call(ctx, 'b', 2);
                gecikmeli.call(ctx, 'c', 3);
                const aninda = cagri;
                await new Promise(function (r) { window.__gercekST(r, 60); });
                const ilkToplam = cagri;
                const ilkArg = sonArgumanlar ? sonArgumanlar.slice() : null;
                gecikmeli.call(ctx, 'd', 4);
                await new Promise(function (r) { window.__gercekST(r, 60); });
                return {
                    aninda: aninda,
                    ilk_toplam: ilkToplam,
                    ilk_argumanlar: ilkArg,
                    toplam: cagri,
                    son_argumanlar: sonArgumanlar ? sonArgumanlar.slice() : null,
                    bu_korundu: sonBu === ctx,
                };
            } finally {
                window.setTimeout = eskiST;
                window.clearTimeout = eskiCT;
            }
        });

        dene('ld_ek_yolu_coz', () => {
            const zarf = JSON.stringify({
                path: '/tmp/kayit.png',
                drive_id: 'DRIVE1',
                name: 'kayit.png',
                ext: '.png',
            });
            const gecerli = ldEkYoluCoz(zarf);
            const duz = ldEkYoluCoz('/tmp/duz yol.png');
            const bozuk = ldEkYoluCoz('{bozuk json');
            const bos = ldEkYoluCoz('');
            const nullGirdi = ldEkYoluCoz(null);
            return {
                gecerli: gecerli,
                duz: duz,
                bozuk: bozuk,
                bos: bos,
                null_girdi: nullGirdi,
                duz_drive_bos: !duz.drive_id,
                gecerli_drive: gecerli.drive_id,
            };
        });

        dene('ld_url_gecerli', () => ({
            javascript: ldUrlGecerli('javascript:alert(1)'),
            http: ldUrlGecerli('http://ornek.com/a.png'),
            https: ldUrlGecerli('https://ornek.com/a.png'),
            file: ldUrlGecerli('file:///tmp/a.png'),
            data_resim: ldUrlGecerli('data:image/png;base64,AAAA'),
            data_html: ldUrlGecerli('data:text/html,<script>alert(1)</script>'),
            sayi: ldUrlGecerli(123),
        }));

        dene('ld_drive_liste_coz', () => {
            const gecerli = ldDriveListeCoz(JSON.stringify({
                ok: true,
                dosyalar: [
                    { id: 'D1', name: 'kayit.png', mimeType: 'image/png', size: '1024', modifiedTime: '2026-01-02T03:04:05Z' },
                    { name: 'id-yok.png' },
                    { id: 'D2' },
                    'bozuk-satir',
                    null,
                ],
            }));
            const hatali = ldDriveListeCoz(JSON.stringify({ ok: false, hata: 'drive bağlantısı yok' }));
            const bozuk = ldDriveListeCoz('{bozuk json');
            const bos = ldDriveListeCoz('');
            const sayi = ldDriveListeCoz(42);
            return {
                gecerli_ok: gecerli.ok,
                gecerli_sayi: gecerli.dosyalar.length,
                gecerli_ilk_id: gecerli.dosyalar[0].id,
                gecerli_ilk_ad: gecerli.dosyalar[0].name,
                gecerli_hata: gecerli.hata,
                gecerli_boyut: gecerli.dosyalar[0].size,
                hatali_ok: hatali.ok,
                hatali_hata: hatali.hata,
                hatali_bos_liste: hatali.dosyalar.length === 0,
                bozuk_ok: bozuk.ok,
                bos_ok: bos.ok,
                sayi_ok: sayi.ok,
            };
        });

        dene('ld_ekler_render', () => {
            const eskiYarat = document.createElement;
            document.createElement = function (etiket) { return zenginEl(etiket); };
            try {
                const goruntu = zenginEl('div');
                renderLDEkler(goruntu, [
                    { type: 'resim', path: '/tmp/x.png', label: 'Resim: x.png', drive_id: 'D9' },
                    { type: 'prosedur', label: 'P1' },
                ], 'goruntule');
                const gk = goruntu.children;
                const duzenle = zenginEl('div');
                renderLDEkler(duzenle, [
                    { type: 'resim', path: '/tmp/x.png', label: 'Resim: x.png' },
                    { type: 'prosedur', label: 'P1' },
                ], 'duzenle');
                const dk = duzenle.children;
                const silmeSay = function (el) {
                    return el.children.filter(function (c) { return c.tag === 'button'; }).length;
                };
                return {
                    goruntu_sayisi: gk.length,
                    goruntu_resim_tip: gk[0].dataset.ldTip,
                    goruntu_resim_cursor: gk[0].classList.contains('cursor-pointer'),
                    goruntu_resim_role: gk[0].getAttribute('role'),
                    goruntu_resim_silme: silmeSay(gk[0]),
                    goruntu_pros_role: gk[1].getAttribute('role'),
                    goruntu_pros_silme: silmeSay(gk[1]),
                    duzenle_sayisi: dk.length,
                    duzenle_resim_tip: dk[0].dataset.ldTip,
                    duzenle_resim_role: dk[0].getAttribute('role'),
                    duzenle_resim_silme: silmeSay(dk[0]),
                    duzenle_resim_idx: dk[0].dataset.ldIdx,
                    duzenle_pros_silme: silmeSay(dk[1]),
                };
            } finally {
                document.createElement = eskiYarat;
            }
        });

        dene('guide_arama', () => {
            const kur = guideKur();
            try {
                filterGuide('envanter');
                const gorunur = kur.liste.children.filter(function (c) {
                    return c.toggleKayit.some(function (t) { return t.ad === 'hidden' && t.deger === false; });
                }).map(function (c) { return c.innerText; });
                const gizli = kur.liste.children.filter(function (c) {
                    return c.toggleKayit.some(function (t) { return t.ad === 'hidden' && t.deger === true; });
                }).length;
                return {
                    toplam: kur.liste.children.length,
                    gorunur: gorunur,
                    gizli: gizli,
                    detayda_anahtar: kur.detay.sonHtml.indexOf('8. Envanter (Lab & Proje)') !== -1,
                    yazim: kur.detay.yazim,
                };
            } finally {
                kur.geriAl();
            }
        });

        dene('guide_onbellek', () => {
            const kur = guideKur();
            try {
                const anahtar8 = '8. Envanter (Lab & Proje)';
                const anahtar1 = '1. Genel Bakış';
                guideDetailRenderedKey = null;
                guideDetailCache.clear();
                showGuideDetail(anahtar8);
                const ilk_yazim = kur.detay.yazim;
                showGuideDetail(anahtar8);
                const ayni_yazim = kur.detay.yazim;
                guideDetailRenderedKey = null;
                const boyut_once = guideDetailCache.size;
                showGuideDetail(anahtar1);
                const yeni_yazim = kur.detay.yazim;
                const ilk_html = kur.detay.sonHtml;
                guideDetailRenderedKey = null;
                showGuideDetail(anahtar1);
                return {
                    ilk_yazim: ilk_yazim,
                    ayni_yazim: ayni_yazim,
                    boyut_once: boyut_once,
                    boyut_sonra: guideDetailCache.size,
                    yeni_yazim: yeni_yazim,
                    tekrar_yazim: kur.detay.yazim,
                    html_esit: kur.detay.sonHtml === ilk_html,
                    anahtar_1_var: ilk_html.indexOf(anahtar1) !== -1,
                    anahtar_8_onbellekte: guideDetailCache.has(anahtar8),
                };
            } finally {
                kur.geriAl();
            }
        });

        dene('updateUI_ayni_payload', () => {
            const sayac = { files: 0, envanter: 0, prosedurler: 0, lab: 0, deneyler: 0, yapilacaklar: 0 };
            const eslestir = {
                renderProjectFiles: 'files',
                renderEnvanter: 'envanter',
                renderProsedurler: 'prosedurler',
                renderLabDefteri: 'lab',
                renderDeneyler: 'deneyler',
                renderYapilacaklar: 'yapilacaklar',
            };
            const orijinal = {};
            Object.keys(eslestir).forEach(function (ad) {
                orijinal[ad] = window[ad];
                window[ad] = function () { sayac[eslestir[ad]] += 1; };
            });
            const eskiBul = document.getElementById;
            const kayitli = {};
            document.getElementById = function (id) {
                if (!kayitli[id]) kayitli[id] = zenginEl('div');
                return kayitli[id];
            };
            const veri = {
                onboarding_done: true,
                user_profile: { title: '', name: 'Test User', orcid: '', institute: '' },
                stats: { active_project_name: '', total_files: 0 },
                projects: [],
                recent_files: [],
                active_pid: null,
                active_project: null,
            };
            let sonuc = null;
            try {
                sonOnboardingDone = true;
                updateUI(veri, false);
                const ilk = Object.assign({}, sayac);
                updateUI(veri, true);
                const ayni = Object.assign({}, sayac);
                updateUI(veri, false);
                const tekrar = Object.assign({}, sayac);
                sonuc = {
                    ilk: ilk,
                    ayni: ayni,
                    tekrar: tekrar,
                    veri_baglandi: window.currentProjectData === veri,
                };
            } finally {
                document.getElementById = eskiBul;
                Object.keys(orijinal).forEach(function (ad) { window[ad] = orijinal[ad]; });
            }
            return sonuc;
        });

        dene('signature_modal_callback', () => {
            const eskiBul = document.getElementById;
            const eskiBackend = window.pyBackend;
            const modal = zenginEl('div');
            const aciklama = zenginEl('p');
            const sifreAlani = zenginEl('input');
            modal.classList.add('hidden');
            const elemanlar = {
                'signature-modal': modal,
                'sig-action-desc': aciklama,
                'sig-pwd': sifreAlani,
            };
            document.getElementById = function (id) {
                return elemanlar[id] || null;
            };
            try {
                let backendCallbackSayac = 0;
                let girilenSifre = '';
                window.pyBackend = {
                    check_master_password: function (pwd, cb) {
                        girilenSifre = pwd;
                        cb(true);
                    },
                };
                showSignatureModal('Görevi Tamamlama', function () {
                    backendCallbackSayac += 1;
                });
                const acildiBackend = !modal.classList.contains('hidden');
                const aciklamaMetni = aciklama.innerText;
                sifreAlani.value = 'gizli123';
                submitSignature();
                const kapandiBackend = modal.classList.contains('hidden');

                let fallbackCallbackSayac = 0;
                window.pyBackend = null;
                showSignatureModal('Görevi Tamamlama', function () {
                    fallbackCallbackSayac += 1;
                });
                const acildiYokken = !modal.classList.contains('hidden');
                sifreAlani.value = 'gizli123';
                submitSignature();
                const kapandiYokken = modal.classList.contains('hidden');

                return {
                    acildi_backend: acildiBackend,
                    aciklama_metni: aciklamaMetni,
                    girilen_sifre: girilenSifre,
                    kapandi_backend: kapandiBackend,
                    callback_backend: backendCallbackSayac,
                    acildi_yokken: acildiYokken,
                    kapandi_yokken: kapandiYokken,
                    callback_yokken: fallbackCallbackSayac,
                };
            } finally {
                document.getElementById = eskiBul;
                window.pyBackend = eskiBackend;
            }
        });
        dene('ld_not_sil_onayla', () => {
            const eskiBackend = window.pyBackend;
            const eskiAlert = typeof showModernAlert !== 'undefined' ? showModernAlert : undefined;
            const eskiConfirm = typeof showCustomConfirm !== 'undefined' ? showCustomConfirm : undefined;
            const uyarilar = [];
            const onaylar = [];
            const silinenIdler = [];
            let sonrakiOnay = false;
            try {
                window.pyBackend = {
                    delete_lab_defteri_html: function (id) {
                        silinenIdler.push(id);
                    },
                };
                showModernAlert = function (baslik, mesaj, tip) {
                    uyarilar.push({ baslik: baslik, mesaj: mesaj, tip: tip });
                };
                showCustomConfirm = function (baslik, mesaj, cb) {
                    onaylar.push({ baslik: baslik, mesaj: mesaj });
                    if (typeof cb === 'function') cb(sonrakiOnay);
                };

                ldNotSilOnayla({ id: 'acil-1', undeletable: true });
                const acilSonrasiSilinen = silinenIdler.length;
                const acilSonrasiOnay = onaylar.length;

                sonrakiOnay = false;
                ldNotSilOnayla({ id: 'not-42', tarih: '2026-11-17' });
                const redSonrasiSilinen = silinenIdler.length;

                sonrakiOnay = true;
                ldNotSilOnayla({ id: 'not-42', tarih: '2026-11-17' });

                return {
                    uyari_sayisi: uyarilar.length,
                    uyari_baslik: uyarilar[0] ? uyarilar[0].baslik : null,
                    acil_sonrasi_silinen: acilSonrasiSilinen,
                    acil_sonrasi_onay: acilSonrasiOnay,
                    red_sonrasi_silinen: redSonrasiSilinen,
                    onay_sayisi: onaylar.length,
                    silinen_idler: silinenIdler,
                };
            } finally {
                window.pyBackend = eskiBackend;
                showModernAlert = eskiAlert;
                showCustomConfirm = eskiConfirm;
            }
        });
        dene('envanter_sekme_ayrimi', () => {
            const eskiBul = document.getElementById;
            const eskiOlustur = document.createElement;
            const eskiVeri = window.currentProjectData;
            const listEl = zenginEl('tbody');
            const countProjeEl = zenginEl('span');
            const countLabEl = zenginEl('span');
            const tabProjeEl = zenginEl('button');
            const tabLabEl = zenginEl('button');
            const titleEl = zenginEl('span');
            const searchEl = zenginEl('input');
            const elemanlar = {
                'project-envanter-list': listEl,
                'env-count-proje': countProjeEl,
                'env-count-lab': countLabEl,
                'env-tab-proje': tabProjeEl,
                'env-tab-lab': tabLabEl,
                'envanter-title': titleEl,
                'envanter-search': searchEl,
            };
            document.getElementById = function (id) {
                return elemanlar[id] || null;
            };
            document.createElement = function (etiket) {
                const el = zenginEl(etiket);
                if (etiket === 'tr') {
                    el.lastElementChild = zenginEl('td');
                }
                return el;
            };
            try {
                window.currentProjectData = {
                    active_pid: 'p-1',
                    stats: { active_project_name: 'Alfa Projesi' },
                    active_project: {
                        envanter: [
                            { eid: 'e-proje-1', ad: 'Etanol Proje', kapsam: 'proje', miktar: 500, birim: 'mL' },
                            { eid: 'e-lab-1', ad: 'Aseton Lab', kapsam: 'lab', miktar: 2, birim: 'L' },
                        ],
                    },
                };

                setEnvanterSekme('proje');
                const projeHtml = listEl.children.map((c) => c.innerHTML).join(' ');
                const projeSatir = listEl.children.length;
                const projeSayac = countProjeEl.innerText;
                const labSayac = countLabEl.innerText;

                setEnvanterSekme('lab');
                const labHtml = listEl.children.map((c) => c.innerHTML).join(' ');

                return {
                    count_proje: projeSayac,
                    count_lab: labSayac,
                    proje_sekme_satir: projeSatir,
                    proje_sekme_proje_var: projeHtml.includes('Etanol Proje'),
                    proje_sekme_lab_yok: !projeHtml.includes('Aseton Lab'),
                    lab_sekme_satir: listEl.children.length,
                    lab_sekme_lab_var: labHtml.includes('Aseton Lab'),
                    lab_sekme_proje_yok: !labHtml.includes('Etanol Proje'),
                };
            } finally {
                document.getElementById = eskiBul;
                document.createElement = eskiOlustur;
                window.currentProjectData = eskiVeri;
            }
        });
        dene('gorev_siralama', () => {
            const orijinal = [
                { id: 'eski', task: 'Eski görev', due_date: '2025-01-10' },
                { id: 'tarihsiz1', task: 'Tarihsiz ilk', due_date: '' },
                { id: 'plan_yeni', task: 'Plan yeni', plan_date: '2026-11-20', due_date: '2024-01-01' },
                { id: 'ayni_yeni', task: 'Aynı yeni', plan_date: '2026-11-20' },
                { id: 'tarihsiz2', task: 'Tarihsiz son', due_date: null },
            ];
            const kopyaIdler = orijinal.map((g) => g.id);
            const siraliIdler = plannerGorevSirala(orijinal).map((g) => g.id);
            const orijinalKorundu = JSON.stringify(orijinal.map((g) => g.id)) === JSON.stringify(kopyaIdler);

            const eskiBul = document.getElementById;
            const eskiOlustur = document.createElement;
            const eskiVeri = window.currentProjectData;
            const listEl = zenginEl('tbody');
            const titleEl = zenginEl('h2');
            const searchEl = zenginEl('input');
            const elemanlar = {
                'yapilacaklar-title': titleEl,
                'yapilacaklar-search': searchEl,
                'project-yapilacaklar-list': listEl,
                'yap-stat-total': zenginEl('span'),
                'yap-stat-done': zenginEl('span'),
                'yap-stat-late': zenginEl('span'),
                'yap-stat-pending': zenginEl('span'),
            };
            document.getElementById = function (id) {
                return elemanlar[id] || zenginEl('div');
            };
            document.createElement = function (etiket) {
                const el = zenginEl(etiket);
                if (etiket === 'tr') {
                    const tds = [0, 1, 2, 3, 4, 5].map(() => {
                        const td = zenginEl('td');
                        td.querySelector = () => zenginEl('button');
                        return td;
                    });
                    el.querySelectorAll = (sel) => (sel === 'td' ? tds : []);
                }
                return el;
            };
            try {
                window.currentProjectData = {
                    user_profile: { name: 'Test User' },
                    stats: { active_project_name: 'Sıralama Projesi' },
                    active_project: {
                        deneyler: [{ id: 'exp-1', ad: 'Deney 1' }],
                        todo_list: [
                            { id: 't1', experiment_id: 'exp-1', task: 'Görev Eski', due_date: '2025-03-01', assigned_to: ['Cem'] },
                            { id: 't_baska', experiment_id: 'exp-2', task: 'Başka Deney', due_date: '2099-01-01', assigned_to: ['Cem'] },
                            { id: 't2', experiment_id: 'exp-1', task: 'Görev Tarihsiz', due_date: '', assigned_to: ['Cem'] },
                            { id: 't3', experiment_id: 'exp-1', task: 'Görev Yeni', plan_date: '2026-10-05', assigned_to: ['Cem'] },
                            { id: 't4', experiment_id: 'exp-1', task: 'Görev Aynı Yeni', plan_date: '2026-10-05', assigned_to: ['Cem'] },
                        ],
                    },
                };

                renderYapilacaklar();
                const renderSirasi = listEl.children.map((tr) => {
                    const m = tr.innerHTML.match(/title="([^"]+)"/);
                    return m ? m[1] : '';
                });
                const deneySirasi = deneyPlanlamaGorevleri('exp-1').map((g) => g.id);

                return {
                    sirali_idler: siraliIdler,
                    orijinal_korundu: orijinalKorundu,
                    render_sirasi: renderSirasi,
                    deney_sirasi: deneySirasi,
                };
            } finally {
                document.getElementById = eskiBul;
                document.createElement = eskiOlustur;
                window.currentProjectData = eskiVeri;
            }
        });
        return JSON.stringify(sonuc);
    })()`,
    baglam,
    { filename: 'js_smoke_inline.js' }
);

ciktisi.then(
    function (json) {
        process.stdout.write(json + '\n');
        process.exit(yuklemeHatalari.length ? 1 : 0);
    },
    function (hata) {
        process.stderr.write(String((hata && hata.stack) || hata) + '\n');
        process.exit(1);
    }
);
