
        function toggleEmergencyModal(show) {
            const modal = document.getElementById('emergency-modal');
            if(show) {
                modal.classList.remove('hidden');
                document.getElementById('emergency-desc').value = '';
            } else {
                modal.classList.add('hidden');
            }
        }
        
        function submitEmergency() {
            const eType = document.getElementById('emergency-type').value;
            const eDesc = document.getElementById('emergency-desc').value.trim();
            
            if(!eDesc) {
                showModernAlert('Eksik Alan', 'Lütfen açıklama girin.', 'warning');
                return;
            }
            
            if(pyBackend) {
                pyBackend.trigger_emergency(eType, eDesc);
            } else {
                showModernAlert('Bağlantı Hatası', 'Backend bağlantısı yok.', 'critical');
            }
            toggleEmergencyModal(false);
        }

        function toggleProfileMenu(show) {
            const modal = document.getElementById('profile-modal');
            if (show) {
                modal.style.display = 'flex';
            } else {
                modal.style.display = 'none';
            }
        }

        function saveProfile() {
            const title = document.getElementById('modal-profile-title').value;
            const name = document.getElementById('modal-profile-name').value.trim();
            const orcid = document.getElementById('modal-profile-orcid').value.trim();
            const institute = document.getElementById('modal-profile-institute').value.trim();
            
            let displayName = name;
            if (title) displayName = title + " " + name;
            if (displayName.trim() === "") displayName = "Dr. Araştırmacı";
            
            document.getElementById('user-name').innerText = displayName;
            
            if (pyBackend && pyBackend.save_profile) {
                pyBackend.save_profile(title, name, orcid, institute);
            }
            
            toggleProfileMenu(false);
        }

        // Onboarding Wizard functions
        function showOnboardingWizard(show) {
            const modal = document.getElementById('onboarding-wizard-modal');
            if (show) {
                modal.style.display = 'flex';
                showOnboardingStep(1);
            } else {
                modal.style.display = 'none';
            }
        }
        let currentOnboardingStep = 1;
        function showOnboardingStep(step) {
            currentOnboardingStep = step;
            document.querySelectorAll('.onboarding-step').forEach(el => el.classList.add('hidden'));
            document.getElementById('onboarding-step-' + step).classList.remove('hidden');
            
            // update buttons
            document.getElementById('btn-onboarding-prev').classList.toggle('hidden', step === 1);
            if (step === 3) {
                document.getElementById('btn-onboarding-next').innerText = "TAMAMLA";
            } else {
                document.getElementById('btn-onboarding-next').innerText = "İLERİ";
            }
        }
        function nextOnboardingStep() {
            if (currentOnboardingStep < 3) {
                showOnboardingStep(currentOnboardingStep + 1);
            } else {
                submitOnboarding();
            }
        }
        function prevOnboardingStep() {
            if (currentOnboardingStep > 1) {
                showOnboardingStep(currentOnboardingStep - 1);
            }
        }
        function submitOnboarding() {
            const title = document.getElementById('onb-title').value;
            const name = document.getElementById('onb-name').value.trim();
            const orcid = document.getElementById('onb-orcid').value.trim();
            const inst = document.getElementById('onb-inst').value.trim();
            const masterPwd = document.getElementById('onb-master-pwd').value;
            const encEnabled = document.getElementById('onb-enc').checked;
            
            if (!name) {
                showModernAlert('Eksik Alan', 'Lütfen isminizi girin.', 'warning');
                showOnboardingStep(2);
                return;
            }
            if (!masterPwd) {
                showModernAlert('Eksik Alan', 'Lütfen bir Master Şifre belirleyin.', 'warning');
                showOnboardingStep(3);
                return;
            }
            
            if (window.pyBackend && window.pyBackend.complete_onboarding) {
                window.pyBackend.complete_onboarding(encEnabled, masterPwd, title, name, orcid, inst);
                showOnboardingWizard(false);
            }
        }

        // Project Creator functions
        function showProjectCreator(show) {
            const modal = document.getElementById('project-creator-modal');
            if (show) {
                document.getElementById('new-project-name').value = '';
                modal.classList.remove('hidden');
            } else {
                modal.classList.add('hidden');
            }
        }
        function submitProjectCreator() {
            const name = document.getElementById('new-project-name').value.trim();
            if (!name) {
                showModernAlert('Geçersiz Giriş', 'Proje adı boş olamaz.', 'warning');
                return;
            }
            if (window.pyBackend && window.pyBackend.create_project_html) {
                window.pyBackend.create_project_html(name);
                showProjectCreator(false);
            }
        }

        // Çözelti Hesap Sihirbazı — uygulama cozelti.js'te (JS_ORDER'dan sonra
        // yüklenir); buradaki köprü onclick çağrısını gerçek impl'a yönlendirir.
        function showHesapSihirbazi() {
            if (typeof window.hesapSihirbaziAc === 'function') {
                window.hesapSihirbaziAc();
            }
        }

        // Project Share Input
        function showShareInputModal(show) {
            const modal = document.getElementById('share-input-modal');
            if (show) {
                document.getElementById('share-recipient-email').value = '';
                modal.classList.remove('hidden');
            } else {
                modal.classList.add('hidden');
            }
        }
        function submitShareProject() {
            const email = document.getElementById('share-recipient-email').value.trim();
            if (!email) {
                showModernAlert('Geçersiz Giriş', 'Lütfen geçerli bir e-posta adresi girin.', 'warning');
                return;
            }
            if (window.pyBackend && window.pyBackend.share_project_html) {
                window.pyBackend.share_project_html(email);
                showShareInputModal(false);
            }
        }

        // Project Share Display
        function showProjectShareModal(show, code = "") {
            const modal = document.getElementById('project-share-modal');
            if (show) {
                document.getElementById('share-project-code').value = code;
                modal.classList.remove('hidden');
            } else {
                modal.classList.add('hidden');
            }
        }
        function copyShareCode() {
            const input = document.getElementById('share-project-code');
            input.select();
            document.execCommand('copy');
            showModernAlert('Kopyalandı', 'Katılım kodu panoya kopyalandı! ✓', 'info');
        }

        // Table Creator functions
        let tableParentFolderId = "";
        function showTableCreator(show, parentFolderId = "") {
            const modal = document.getElementById('table-creator-modal');
            if (show) {
                tableParentFolderId = parentFolderId;
                document.getElementById('table-creator-name').value = '';
                document.getElementById('table-creator-rows').value = '5';
                document.getElementById('table-creator-cols').value = '3';
                buildTableCreatorGrid();
                modal.classList.remove('hidden');
            } else {
                modal.classList.add('hidden');
            }
        }
        function buildTableCreatorGrid() {
            const rows = parseInt(document.getElementById('table-creator-rows').value) || 5;
            const cols = parseInt(document.getElementById('table-creator-cols').value) || 3;
            const headerContainer = document.getElementById('table-creator-headers');
            const bodyContainer = document.getElementById('table-creator-body');
            
            headerContainer.innerHTML = '';
            bodyContainer.innerHTML = '';
            
            // Header
            const trHead = document.createElement('tr');
            trHead.className = "border-b border-[#1e2d4a] bg-[#0c1228]/50";
            
            const thIdx = document.createElement('th');
            thIdx.className = "px-3 py-2 text-xs font-bold text-[#6b7394] uppercase w-12 text-center";
            thIdx.innerText = "#";
            trHead.appendChild(thIdx);
            
            for (let j = 0; j < cols; j++) {
                const th = document.createElement('th');
                th.className = "px-3 py-2 text-xs font-bold text-[#6b7394] uppercase";
                th.innerHTML = `<input type="text" value="Başlık ${j+1}" class="bg-transparent border-b border-transparent hover:border-[#4fdbc8] focus:border-[#4fdbc8] focus:outline-none text-xs font-bold text-[#4fdbc8] w-full py-0.5 px-1">`;
                trHead.appendChild(th);
            }
            headerContainer.appendChild(trHead);
            
            // Body
            for (let i = 0; i < rows; i++) {
                const trRow = document.createElement('tr');
                trRow.className = "border-b border-[#1e2d4a] hover:bg-[rgba(79,219,200,0.02)]";
                
                const tdIdx = document.createElement('td');
                tdIdx.className = "px-3 py-2 text-xs text-[#6b7394] text-center bg-[#0c1228]/20 font-bold";
                tdIdx.innerText = i + 1;
                trRow.appendChild(tdIdx);
                
                for (let j = 0; j < cols; j++) {
                    const td = document.createElement('td');
                    td.className = "px-2 py-1.5 text-sm";
                    td.innerHTML = `<input type="text" class="bg-transparent border border-transparent hover:border-[#1e2d4a]/50 focus:bg-[#111a30] focus:border-[#4fdbc8]/50 focus:outline-none text-sm text-[#e2e8f8] w-full py-1 px-2 rounded transition-all">`;
                    trRow.appendChild(td);
                }
                bodyContainer.appendChild(trRow);
            }
        }
        function submitTableCreator() {
            const filename = document.getElementById('table-creator-name').value.trim();
            if (!filename) {
                showModernAlert('Geçersiz Giriş', 'Dosya adı boş olamaz.', 'warning');
                return;
            }
            
            const headerInputs = document.querySelectorAll('#table-creator-headers input');
            const headers = [];
            headerInputs.forEach(input => headers.push(input.value.trim() || ''));
            
            const bodyRows = document.querySelectorAll('#table-creator-body tr');
            const rowsData = [];
            bodyRows.forEach(tr => {
                const row = [];
                const inputs = tr.querySelectorAll('input');
                inputs.forEach(input => row.push(input.value.trim() || ''));
                rowsData.push(row);
            });
            
            if (window.pyBackend && window.pyBackend.save_table_html) {
                window.pyBackend.save_table_html(filename, JSON.stringify(headers), JSON.stringify(rowsData), tableParentFolderId);
                showTableCreator(false);
            }
        }

        // Usage Guide functions
        function showGuideModal(show) {
            const modal = document.getElementById('guide-modal');
            if (show) {
                filterGuide('');
                document.getElementById('guide-search').value = '';
                modal.style.display = 'flex';
            } else {
                modal.style.display = 'none';
            }
        }
        const guideContent = {
            "1. Genel Bakış": "LabMate, laboratuvar araştırmacıları için geliştirilmiş çok amaçlı bir veri yönetim platformudur.<br><br>• <b>Yeni Proje</b>: Sol paneldeki ＋ Yeni Proje butonuyla başlık girin.<br>• <b>Drive Sync</b>: Ayarlar'dan Google Drive bağlantısı kurabilirsiniz.",
            "2. To-Do Yönetimi": "• <b>Görev Ekle</b>: Her projenin yapılacaklar listesi vardır.<br>• <b>Seçenekler</b>: Tarih ve kişi atama isteğe bağlıdır.<br>• <b>Hatırlatıcılar</b>: Bitiş tarihinden önce PC bildirimleri kurabilirsiniz.<br>• <b>İmza</b>: Tamamlama sırasında 21 CFR Part 11 uyumlu elektronik imza sorulur.",
            "3. Lab Defteri & Ses": "• <b>Not Ekle</b>: Manuel metin veya Faster-Whisper AI ile ses kaydı.<br>• <b>Otomatik Sözlük</b>: Prosedürdeki malzemeler AI sözlüğüne öğretilir.",
            "4. Prosedürler (SOP)": "• <b>Malzeme Listesi</b>: SOP için miktar + birim girin.<br>• <b>Adımlar</b>: Detaylı prosedür akış şemasını çizin.",
            "5. Dosyalar & Tablolar": "• <b>Klasörler</b>: Klasör hiyerarşisi oluşturun.<br>• <b>Tablo Oluşturucu</b>: CSV formatında veri tablosu şablonu oluşturun.<br>• <b>Sağ Tık</b>: Dosyalara sağ tıklayarak silebilir, indirebilir veya yeniden adlandırabilirsiniz.",
            "6. Ayarlar & Senkron": "• <b>Tema</b>: Arayüz renk teması ayarları.<br>• <b>Google Drive</b>: Zero-Knowledge bulut eşitleme ayarları.",
            "7. LaTeX Quantum Editörü": `
<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">📝 Genel Bakış</h4>
<p>LaTeX Quantum, LabMate içerisinde entegre modern bir LaTeX düzenleme ortamıdır. Bilimsel makale, tez, rapor ve sunumlarınızı kolayca oluşturabilirsiniz.</p>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">⌨️ Klavye Kısayolları</h4>
<table class="w-full text-xs border-collapse my-2">
<tr class="border-b border-[#1e2d4a]"><td class="py-1.5 pr-4 font-mono text-[#ffd700]">Ctrl+Z</td><td>Geri Al</td></tr>
<tr class="border-b border-[#1e2d4a]"><td class="py-1.5 pr-4 font-mono text-[#ffd700]">Ctrl+Y</td><td>Yinele</td></tr>
<tr class="border-b border-[#1e2d4a]"><td class="py-1.5 pr-4 font-mono text-[#ffd700]">Ctrl+B</td><td>Kalın (\\textbf{})</td></tr>
<tr class="border-b border-[#1e2d4a]"><td class="py-1.5 pr-4 font-mono text-[#ffd700]">Ctrl+I</td><td>İtalik (\\textit{})</td></tr>
<tr class="border-b border-[#1e2d4a]"><td class="py-1.5 pr-4 font-mono text-[#ffd700]">Ctrl+F</td><td>Bul/Değiştir</td></tr>
<tr class="border-b border-[#1e2d4a]"><td class="py-1.5 pr-4 font-mono text-[#ffd700]">Ctrl+/</td><td>Yorum Satırı Toggle</td></tr>
<tr class="border-b border-[#1e2d4a]"><td class="py-1.5 pr-4 font-mono text-[#ffd700]">Ctrl+M</td><td>Matris Sihirbazı</td></tr>
<tr class="border-b border-[#1e2d4a]"><td class="py-1.5 pr-4 font-mono text-[#ffd700]">Ctrl+E</td><td>Denklem Ekle</td></tr>
<tr class="border-b border-[#1e2d4a]"><td class="py-1.5 pr-4 font-mono text-[#ffd700]">Ctrl+Shift+F</td><td>Kod Formatla</td></tr>
<tr class="border-b border-[#1e2d4a]"><td class="py-1.5 pr-4 font-mono text-[#ffd700]">Ctrl+Shift+I</td><td>İstatistik Paneli</td></tr>
<tr class="border-b border-[#1e2d4a]"><td class="py-1.5 pr-4 font-mono text-[#ffd700]">Tab</td><td>Sonraki tab stop / Girinti artır</td></tr>
<tr><td class="py-1.5 pr-4 font-mono text-[#ffd700]">Shift+Tab</td><td>Önceki tab stop / Girinti azalt</td></tr>
</table>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">📁 Dosya İşlemleri</h4>
<p><b>Dosya Açma:</b> Dosya menüsünden "Aç" seçin. .tex, .txt, .sty, .cls dosyalarını destekler. Modern tarayıcılarda (Chrome, Edge) File System Access API ile doğrudan diskten açılır. Firefox/Safari'de fallback dosya dialogu kullanılır.</p>
<p class="mt-2"><b>Kaydetme:</b> Otomatik kaydetme 60 saniyede bir çalışır. Manuel kaydetme için Dosya > Kaydet veya toolbar'daki Kaydet butonu.</p>
<p class="mt-2"><b>PDF Dışa Aktar:</b> Dosya menüsünden "Dışa Aktar" seçerek PDF oluşturun.</p>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">🎨 Tema Sistemi</h4>
<p>5 farklı tema mevcuttur:</p>
<ul class="list-disc pl-5 mt-2 space-y-1 text-xs">
<li><b>Cyber Dark</b> (varsayılan) - Koyu neon tema, gece çalışması için ideal</li>
<li><b>Dimmed</b> - Tokyo Night esintili lacivert-mor tema</li>
<li><b>Amber</b> - Sıcak amber tonları, eski kağıt hissi</li>
<li><b>Sepia</b> - Sıcak kırık beyaz, eski kitap sayfası hissi</li>
<li><b>Clean Light</b> - Saf beyaz kağıt, gündüz çalışması için ideal</li>
</ul>
<p class="mt-2">Tema değiştirme: Navbar'daki tema butonu veya Ayarlar > Tema. Tema tercihi otomatik kaydedilir.</p>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">👁️ Göz Koruma Modu</h4>
<p>Ayarlar menüsünden erişilen göz koruma modu, mavi ışık filtresi uygular. 0-100% arası ayarlanabilir滑int ile filtrenin yoğunluğunu değiştirebilirsiniz. Gece çalışmalarında göz yorgunluğunu azaltır.</p>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">✂️ Snippet Sistemi (Tab Stop)</h4>
<p>Editör, "||" işaretçili akıllı snippet sistemi kullanır. Snippet eklendiğinde cursor ilk ||'nin arasına yerleştirilir. <b>Tab</b> tuşu ile sonraki ||'ye, <b>Shift+Tab</b> ile önceki ||'ye geçebilirsiniz.</p>
<p class="mt-2">Kullanılabilir snippet'ler:</p>
<ul class="list-disc pl-5 mt-2 space-y-1 text-xs">
<li>Ekle menüsü: Bölüm, Matematik Ortamı, Figür, Liste, Kesir, Karekök</li>
<li>Toolbar: § (section), §§ (subsection), √ (sqrt), a/b (frac)</li>
<li>Sidebar snippets paneli: 12 farklı şablon</li>
</ul>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">🔍 Yazım Denetimi</h4>
<p>Gerçek zamanlı yazım denetimi nspell kütüphanesi ile çalışır. İngilizce ve Türkçe sözlük desteklenir. Hatalı kelimeler kırmızı dalgalı çizgi ile işaretlenir. Tıklayarak önerileri görebilir, yeni kelimeleri sözlüğe ekleyebilirsiniz.</p>
<p class="mt-2">Etkinleştirme: Araçlar > Yazım Denetimi veya toolbar'daki yazım denetimi butonu.</p>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">📊 İstatistikler</h4>
<p>Araçlar > Kelime Sayacı ile belgenizin kapsamlı analizini görün:</p>
<ul class="list-disc pl-5 mt-2 space-y-1 text-xs">
<li>Toplam ve boş olmayan satır sayısı</li>
<li>Karakter (boşluklu ve boşluksuz)</li>
<li>Kelime sayısı ve ortalama kelime uzunluğu</li>
<li>Başlık sayısı (section, subsection, subsubsection)</li>
<li>Atıf ve referans sayısı (cite, ref, label)</li>
<li>Matematik ifade sayısı (equation, align, inline math)</li>
<li>Tablo, şekil, madde (item) sayısı</li>
<li>Paket ve toplam komut sayısı</li>
<li>Tahmini okuma süresi</li>
</ul>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">📐 Kod Formatlama</h4>
<p>Ctrl+Shift+F veya Araçlar > Format ile kodunuzu otomatik olarak formatlayın. \\begin{} ve \\end{} blokları 2 boşluk girinti ile hizalanır. Kodunuz her zaman okunabilir ve düzenli olur.</p>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">📜 Sürüm Geçmişi</h4>
<p>Her kaydetme işlemi otomatik olarak bir versiyon kaydeder. Son 20 versiyon tarayıcıda (localStorage) saklanır. Eski versiyonlar drive'da muhafaza edilir. Sürüm geçmişinde eski ve yeni sürümler arasındaki farkları (diff) görüntüleyebilir, istediğiniz sürümü geri yükleyebilirsiniz.</p>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">🧮 Matematik Araçları</h4>
<p><b>Matris Sihirbazı (Ctrl+M):</b> Satır/sütun sayısını belirleyip matrix, bmatrix, pmatrix, vmatrix tiplerinden birini seçerek matris kodu oluşturun.</p>
<p class="mt-2"><b>Denklem Ekle (Ctrl+E):</b> Hızlıca equation ortamı ekler.</p>
<p class="mt-2"><b>Hızlı Semboller:</b> Toolbar'daki butonlar ile toplam (∑), integral (∫), karekök (√) ve kesir (a/b) sembollerini ekleyin.</p>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">💬 Yorum Satırları</h4>
<p>Ctrl+/ ile seçili satırları LaTeX yorum satırına dönüştürün. Tekrar aynı kısayol ile yorum satırını kaldırın. Bu özellik, deneme yanılma süreçlerinde deneme sürümlerini saklamanızı sağlar.</p>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">🔧 Görünüm Modları</h4>
<p>Navbar'daki üç buton ile editör görünümünü değiştirin:</p>
<ul class="list-disc pl-5 mt-2 space-y-1 text-xs">
<li><b>Böl:</b> Editör ve önizlemeyi yan yana gösterir (varsayılan)</li>
<li><b>Kod:</b> Sadece kod editörünü gösterir</li>
<li><b>Önizle:</b> Sadece LaTeX önizlemesini gösterir</li>
</ul>
<p class="mt-2">Paneller arasındaki ayırıcıyı sürükleyerek genişlik ayarı yapabilirsiniz.</p>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">📂 Sol Menü (Sidebar)</h4>
<p>Sol menü üç sekmeden oluşur:</p>
<ul class="list-disc pl-5 mt-2 space-y-1 text-xs">
<li><b>Gezinti:</b> Belge yapısını (section, subsection) ağaç yapısında gösterir. Tıklayarak ilgili bölüme atlayın.</li>
<li><b>Atıf:</b> Belgedeki tüm atıfları listeler.</li>
<li><b>Şablonlar:</b> Hızlı erişilebilir LaTeX şablonları.</li>
</ul>
<p class="mt-2">Sol menüyü hamburger butonu ile açıp kapatabilirsiniz.</p>
`,
"8. Envanter (Lab & Proje)": `
<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">🧪 Lab Envanteri Nedir?</h4>
<p>Kapsamı <b>Lab</b> olan kayıt, laboratuvar envanterine aittir. Oluşturulan <b>tüm projelerde</b> görünür; sonradan projeye dahil edilen üyeler de aynı listeyi görür. Kayıtlara sol menüdeki <b>🧪 Envanter</b> sekmesinden ulaşılır.</p>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">🔒 Proje Envanteri Nedir?</h4>
<p>Kapsamı <b>Proje özel</b> olan kayıt yalnız seçilen projelerde görünür; başka projelerde ve genel lab listesinde görünmez.</p>
<ul class="list-disc pl-5 mt-2 space-y-1 text-xs">
<li>Detay rozeti: <b>🔒 Proje envanteri</b> veya <b>🌐 Laboratuvar envanteri</b></li>
<li>Listede ad eki: <b>Malzeme - proje</b> / <b>Malzeme - laboratuvar envanteri</b></li>
</ul>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">➕ Nasıl Eklenir?</h4>
<ul class="list-disc pl-5 mt-2 space-y-1 text-xs">
<li>Envanter sekmesi → <b>+ Ekle</b> butonu</li>
<li>Alanlar: <b>Kapsam, Ad, Miktar, Birim, SKT, Saklama, Konum, Uyarı Eşiği</b></li>
<li>Proje seçilmeden girilen kayıt yalnız lab listesine düşer; proje seçilerek girilirse Kapsam otomatik olarak Proje özel olur</li>
</ul>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">🔗 Proje Bağla</h4>
<ul class="list-disc pl-5 mt-2 space-y-1 text-xs">
<li>Listede satıra tıklayın → <b>Detay</b> → <b>+ Proje Bağla</b></li>
<li>Kaydı gören herkes bağlama yapabilir</li>
<li>Bağlanabilir projeler yalnız kullanıcının dahil olduğu projelerle sınırlıdır</li>
</ul>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">☁️ Nasıl Paylaşılır?</h4>
<ul class="list-disc pl-5 mt-2 space-y-1 text-xs">
<li>Bir projeyi paylaştığınızda <b>envanter/</b> klasörü de üyeyle otomatik paylaşılır: <b>envanter/lab</b> + <b>envanter/projeler/&lt;pid&gt;</b></li>
<li>Üye katılırken <b>envanter_ref.json</b> üzerinden bağlantıyı kurar</li>
<li><b>Eşitle</b> butonu Drive ile iki yönlü günceller: 800 ms geciktirmeli itme (push), 60 saniyede bir çekme (pull)</li>
<li>Çevrimdışıysa kayıt <b>senkronsuz</b> gösterilir; bağlantı geri geldiğinde en yeni sürümden birleşir (newest-wins)</li>
<li>Silinen kayıt tombstone olarak kalır ve geri gelmez</li>
</ul>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">📉 Stok Düşme</h4>
<ul class="list-disc pl-5 mt-2 space-y-1 text-xs">
<li>Bir prosedür çalıştığında önce <b>proje stoğu</b>, proje stoğu yoksa <b>lab stoğu</b> azalır</li>
<li>Kayıt üzerindeki <b>stok_dustu</b> işareti sayesinde aynı düşüş ikinci kez uygulanmaz</li>
</ul>

<h4 class="text-[#4fdbc8] font-bold mb-3 mt-4 text-base">🚨 Uyarı Eşiği</h4>
<ul class="list-disc pl-5 mt-2 space-y-1 text-xs">
<li>Miktar <b>Uyarı Eşiği</b> değerine inerse kırmızı toast bildirimi görünür</li>
<li>Bildirim kapatıldığında uyarı o kullanıcı için sessize alınır</li>
<li>Miktar eşik değerinin üzerine çıkarsa uyarı yeniden aktif olur</li>
</ul>
`
        };
        let guideNodes = null;
        let guideDetailRenderedKey = null;
        const guideDetailCache = new Map();
        function guideNodesKur() {
            if (guideNodes) return guideNodes;
            const list = document.getElementById('guide-list');
            if (!list) return null;
            guideNodes = new Map();
            Object.keys(guideContent).forEach(key => {
                const div = document.createElement('div');
                div.className = "p-3 rounded hover:bg-[#111a30] cursor-pointer text-sm font-medium uv-guide-item text-[#e2e8f8] border border-transparent hover:border-[#4fdbc8]/30";
                div.innerText = key;
                div.onclick = () => showGuideDetail(key);
                list.appendChild(div);
                guideNodes.set(key, div);
            });
            return guideNodes;
        }
        function filterGuide(q) {
            const nodes = guideNodesKur();
            const sorgu = String(q || '').trim();
            const keys = [];
            Object.keys(guideContent).forEach(key => {
                const div = nodes ? nodes.get(key) : null;
                const eslesme = esnekEslesirMi(sorgu, key);
                if (div) div.classList.toggle('hidden', !eslesme);
                if (eslesme) keys.push(key);
            });
            if (keys.length > 0) {
                showGuideDetail(keys[0]);
            } else {
                guideDetailRenderedKey = null;
                document.getElementById('guide-detail').innerHTML = '';
            }
        }
        function showGuideDetail(key) {
            if (guideDetailRenderedKey === key) return;
            const detail = document.getElementById('guide-detail');
            let html = guideDetailCache.get(key);
            if (html === undefined) {
                html = `
                <h3 class="text-[#4fdbc8] text-lg font-bold mb-4 border-b border-[#1e2d4a] pb-2">${key}</h3>
                <p class="text-sm text-[#e2e8f8] leading-relaxed">${guideContent[key]}</p>
            `;
                guideDetailCache.set(key, html);
            }
            detail.innerHTML = html;
            guideDetailRenderedKey = key;
        }

        // 21 CFR Part 11 Electronic Signature
        let activeSignatureCallback = null;
        function showSignatureModal(actionDesc, callback) {
            const modal = document.getElementById('signature-modal');
            document.getElementById('sig-action-desc').innerText = actionDesc;
            document.getElementById('sig-pwd').value = '';
            activeSignatureCallback = callback;
            modal.classList.remove('hidden');
        }
        function closeSignatureModal() {
            document.getElementById('signature-modal').classList.add('hidden');
            activeSignatureCallback = null;
        }
        function submitSignature() {
            const pwd = document.getElementById('sig-pwd').value;
            if (!pwd) {
                showModernAlert('Eksik Alan', 'Lütfen şifrenizi girin.', 'warning');
                return;
            }
            const finalizeSignature = () => {
                const cb = activeSignatureCallback;
                closeSignatureModal();
                if (cb) {
                    cb();
                }
            };
            if (window.pyBackend && window.pyBackend.check_master_password) {
                window.pyBackend.check_master_password(pwd, function(success) {
                    if (success) {
                        finalizeSignature();
                    } else {
                        showModernAlert('Güvenlik Hatası', 'Geçersiz Elektronik İmza! İşlem reddedildi.', 'critical');
                    }
                });
            } else {
                finalizeSignature();
            }
        }

        // --- MODAL MESAJ KUTUSU: KUYRUKLU DİYALOGLAR ---
        // Python'dan gelen dialoglar (handlePyAlert) ve JS çağrıları (showModernAlert /
        // showCustomConfirm / showCustomButtons) TEK bir FIFO kuyruğa yazılır. Modal
        // boşken ilk kayıt hemen gösterilir; doluyken sıraya girer. Böylece ikinci bir
        // dialog mevcut dialogun butonlarını ele geçiremez → cevapsız kalan Python
        // QEventLoop'u oluşmaz (uygulama donması önlenir).
        const _MSG_ICON = { 'info': 'ℹ️', 'warning': '⚠️', 'critical': '❌', 'question': '❓' };
        const _MSG_BTN_BASE = 'px-4 py-2 transition-colors rounded text-sm font-bold border-none outline-none cursor-pointer';
        const _MSG_BTN_NO = 'px-4 py-2 transition-colors rounded text-sm font-bold border-none outline-none cursor-pointer bg-[#1e2d4a] text-[#b0b8d0] hover:text-white';
        const _MSG_BTN_YES = 'px-4 py-2 transition-all rounded text-sm font-bold border-none outline-none cursor-pointer bg-[#ff5451] text-white hover:brightness-110 shadow-[0_0_10px_rgba(255,84,81,0.3)]';
        const _MSG_BTN_OK = 'px-4 py-2 transition-all rounded text-sm font-bold border-none outline-none cursor-pointer bg-[#4fdbc8] text-[#0a2a26] hover:brightness-110 shadow-[0_0_10px_rgba(79,219,200,0.3)]';

        let alertQueue = [];           // bekleyen dialoglar (FIFO)
        let currentAlertEntry = null;  // ekrandaki dialog kaydı
        let currentAlertId = null;       // (geriye dönük uyumluluk) aktif Python alert id
        let currentAlertCallback = null; // (geriye dönük uyumluluk) aktif JS callback

        // Kaydı sıraya alır; modal boşsa hemen ekrana getirir.
        function enqueueAlert(entry) {
            alertQueue.push(entry || {});
            pumpAlertQueue();
        }

        // Sıradaki dialogu ekrana alır (yalnız modal boşken).
        function pumpAlertQueue() {
            if (currentAlertEntry || alertQueue.length === 0) return;
            const entry = alertQueue.shift();
            currentAlertEntry = entry;
            currentAlertId = entry.alertId || null;
            currentAlertCallback = entry.callback || null;
            let ok = false;
            try {
                ok = renderAlert(entry);
            } catch (e) {
                ok = false;
            }
            if (!ok) {
                // Modal elemanları yok: cevapsız bırakma (Python donmasın diye)
                // 'reddedildi' cevabı gönderilir, sıradakine geçilir.
                respondAlert(false);
            }
        }

        // Kaydı modal elemanlarına yazar; eleman eksikse false döner (exception atmaz).
        function renderAlert(entry) {
            const modal = document.getElementById('custom-message-box-modal');
            const titleEl = document.getElementById('custom-msg-title');
            const textEl = document.getElementById('custom-msg-text');
            const iconEl = document.getElementById('custom-msg-icon');
            const buttonsEl = document.getElementById('custom-msg-buttons');
            if (!modal || !titleEl || !textEl || !iconEl || !buttonsEl) return false;

            titleEl.innerText = entry.title || '';
            textEl.style.whiteSpace = 'pre-line';
            textEl.textContent = entry.message == null ? '' : String(entry.message);
            iconEl.innerText = _MSG_ICON[entry.type] || (entry.isQuestion ? _MSG_ICON['question'] : _MSG_ICON['info']);

            let specs = (entry.buttons && entry.buttons.length) ? entry.buttons : null;
            if (!specs) {
                specs = entry.isQuestion
                    ? [
                        { text: 'Hayır / İptal', value: false, className: _MSG_BTN_NO },
                        { text: 'Evet / Onayla', value: true, className: _MSG_BTN_YES }
                    ]
                    : [{ text: 'Tamam', value: true, className: _MSG_BTN_OK }];
            }

            buttonsEl.innerHTML = '';
            specs.forEach(function (spec) {
                const btn = document.createElement('button');
                btn.className = spec.className || (_MSG_BTN_BASE + ' bg-[#1e2d4a] text-[#b0b8d0] hover:text-white');
                if (spec.style) btn.style.cssText = spec.style;
                btn.innerText = spec.text;
                btn.onclick = function () { respondAlert(spec.value); };
                buttonsEl.appendChild(btn);
            });

            modal.classList.remove('hidden');
            return true;
        }

        // Tek seferlik modern uyarı göstericisi (native çağrı yerine) — kuyruğa yazar.
        function showModernAlert(title, message, type) {
            type = type || 'info';
            const colorMap = { 'info': '#4fdbc8', 'warning': '#FBBF24', 'critical': '#ff5451', 'question': '#a78bfa' };
            const color = colorMap[type] || '#4fdbc8';
            const textColor = (type === 'warning') ? '#111827' : (type === 'info' ? '#0a2a26' : 'white');
            enqueueAlert({
                alertId: null,
                title: title,
                message: message,
                type: type,
                isQuestion: false,
                callback: null,
                buttons: [{
                    text: 'Tamam',
                    value: true,
                    className: _MSG_BTN_BASE,
                    style: `padding:8px 24px;background:${color};color:${textColor};border:none;border-radius:6px;font-size:14px;font-weight:600;cursor:pointer;`
                }]
            });
        }

        // Python'dan gelen dialog (ModernMessageBox köprüsü) — kuyruğa alır.
        // Eski davranış: tek global currentAlertId → ikinci alert ilk cevabı
        // siliyordu (Python döngüsü sonsuz bekliyordu). Artık sıra vardır.
        function handlePyAlert(alertId, title, message, alertType, isQuestion) {
            enqueueAlert({
                alertId: alertId,
                title: title,
                message: message,
                type: alertType || (isQuestion ? 'question' : 'info'),
                isQuestion: !!isQuestion,
                callback: null
            });
        }

        // Cevabı işler: modalı kapatır → Python'a ve/veya JS callback'e cevabı
        // iletir → sıradaki dialogu gösterir. JS exception'ı ÜRETMEZ; cevap her
        // koşulda yoluna çıkmalı (aksi halde Python'daki iç içe QEventLoop
        // kapanmaz ve uygulama donar).
        function respondAlert(response) {
            const entry = currentAlertEntry;
            const alertId = entry ? entry.alertId : currentAlertId;
            const callback = entry ? entry.callback : currentAlertCallback;

            // Önce temizle: aynı cevap iki kez işlenmesin, kuyruk açılsın.
            currentAlertEntry = null;
            currentAlertId = null;
            currentAlertCallback = null;

            try {
                const modal = document.getElementById('custom-message-box-modal');
                if (modal) modal.classList.add('hidden');
            } catch (e) { /* modal yoksa yut — cevap yolculuğu sürmeli */ }

            // 1) Python tarafı (cevap gitmezse uygulama donar)
            try {
                if (alertId && window.pyBackend && window.pyBackend.alert_response) {
                    window.pyBackend.alert_response(alertId, !!response);
                }
            } catch (e) {
                console.error('alert_response gönderilemedi:', e);
            }

            // 2) JS callback (showCustomConfirm / showCustomButtons)
            try {
                if (typeof callback === 'function') callback(response);
            } catch (e) {
                console.error('alert callback hatası:', e);
            }

            // 3) Sıradaki dialog
            pumpAlertQueue();
        }

        // JS-only onay diyaloğu (native onay penceresi yerine) — kuyruğa yazar;
        // cevap hem callback'e iletilir hem (varsa) Python'a bildirilir.
        function showCustomConfirm(title, message, callback) {
            enqueueAlert({
                alertId: null,
                title: title,
                message: message,
                type: 'question',
                isQuestion: true,
                callback: (typeof callback === 'function') ? callback : null
            });
        }

        // Çok butonlu onay diyaloğu (prosedurler.js::prosCokluOnay için) — kuyruğa yazar.
        // butonlar: [{ text, value, className?, style? }] → callback(value)
        function showCustomButtons(title, message, buttons, callback) {
            enqueueAlert({
                alertId: null,
                title: title,
                message: message,
                type: 'question',
                isQuestion: true,
                callback: (typeof callback === 'function') ? callback : null,
                buttons: buttons || []
            });
        }

        // --- CUSTOM INPUT DIALOG MODAL (kuyruklu) ---
        // Aynı anda tek girdi penceresi görünür; gelen istekler sıraya alınır ki
        // eski callback ezilip Python'un input_response bekleyen döngüsü donmasın.
        let currentInputEntry = null;
        let inputQueue = [];

        function showCustomInput(title, label, defaultText, callback) {
            inputQueue.push({
                title: title,
                label: label,
                defaultText: defaultText,
                callback: (typeof callback === 'function') ? callback : null
            });
            pumpInputQueue();
        }

        function pumpInputQueue() {
            if (currentInputEntry || inputQueue.length === 0) return;
            const entry = inputQueue.shift();
            currentInputEntry = entry;
            let ok = false;
            try {
                const modal = document.getElementById('custom-input-dialog-modal');
                const titleEl = document.getElementById('custom-input-title');
                const labelEl = document.getElementById('custom-input-label');
                const field = document.getElementById('custom-input-field');
                if (modal && titleEl && labelEl && field) {
                    titleEl.innerText = entry.title || '';
                    labelEl.innerText = entry.label || '';
                    field.value = entry.defaultText || '';
                    modal.classList.remove('hidden');
                    setTimeout(function () { field.focus(); }, 100);
                    ok = true;
                }
            } catch (e) {
                ok = false;
            }
            if (!ok) {
                // Modal elemanları yok: cevapsız bırakma — 'iptal' ile kapat, sırayı sürdür.
                const cb = entry.callback;
                currentInputEntry = null;
                try { if (cb) cb(null); } catch (e2) { console.error('input callback hatası:', e2); }
                pumpInputQueue();
            }
        }

        function closeCustomInput(success) {
            const entry = currentInputEntry;
            currentInputEntry = null;
            try {
                const modal = document.getElementById('custom-input-dialog-modal');
                if (modal) modal.classList.add('hidden');
            } catch (e) { /* yut — cevap yolculuğu sürmeli */ }
            let value = '';
            try {
                const field = document.getElementById('custom-input-field');
                if (field) value = field.value;
            } catch (e) { /* yut */ }
            try {
                if (entry && entry.callback) entry.callback(success ? value : null);
            } catch (e) {
                console.error('input callback hatası:', e);
            }
            pumpInputQueue();
        }
        
        // Listen to Enter key on custom input field
        setTimeout(() => {
            const field = document.getElementById('custom-input-field');
            if (field) {
                field.addEventListener('keydown', function(e) {
                    if (e.key === 'Enter') {
                        closeCustomInput(true);
                    }
                });
            }
        }, 1000);
        window.handlePyAlert = handlePyAlert;
        window.respondAlert = respondAlert;
        window.showCustomConfirm = showCustomConfirm;
        window.showCustomButtons = showCustomButtons;
        window.showCustomInput = showCustomInput;
        window.closeCustomInput = closeCustomInput;
        window.showModernAlert = showModernAlert;

        window.showOnboardingWizard = showOnboardingWizard;
        window.showOnboardingStep = showOnboardingStep;
        window.nextOnboardingStep = nextOnboardingStep;
        window.prevOnboardingStep = prevOnboardingStep;
        window.submitOnboarding = submitOnboarding;
        window.showProjectCreator = showProjectCreator;
        window.submitProjectCreator = submitProjectCreator;
        window.showHesapSihirbazi = showHesapSihirbazi;
        window.showShareInputModal = showShareInputModal;
        window.submitShareProject = submitShareProject;
        window.showProjectShareModal = showProjectShareModal;
        window.copyShareCode = copyShareCode;
        window.showTableCreator = showTableCreator;
        window.buildTableCreatorGrid = buildTableCreatorGrid;
        window.submitTableCreator = submitTableCreator;
        window.showGuideModal = showGuideModal;
        window.filterGuide = filterGuide;
        window.showGuideDetail = showGuideDetail;
        window.showSignatureModal = showSignatureModal;
        window.closeSignatureModal = closeSignatureModal;
        window.submitSignature = submitSignature;
        window.debouncedFilterGuide = debounce(function () {
            const el = document.getElementById('guide-search');
            filterGuide(el ? el.value : '');
        }, 200);
