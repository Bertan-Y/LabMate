# -*- mode: python ; coding: utf-8 -*-
# ============================================================
# LabMate Windows Build Spec — V0.9
# ============================================================
# Bu spec, repo kökündeki Linux LabMate.spec'ten şu noktalarda
# farklıdır:
#   1) icon: .png DEĞİL .ico — Windows PyInstaller yalnızca .ico
#      kabul eder. Göreli yol spec dosyasının dizinine
#      (labmate windows/) sabitlenir (PyInstaller _makeabs);
#      LabMate.ico bu klasörde durmalıdır.
#   2) upx=False (EXE + COLLECT) — UPX, SmartScreen/antivirüs
#      tarafından şüpheli görülebilir; engel riski azaltılır.
#   3) excludes listesinden 'numpy' KALDIRILDI — pandas numpy
#      olmadan çalışmaz; eski spec bu yüzden kırılgandı.
#   4) hiddenimports: Linux-only keyring/plyer backend'leri
#      çıkarıldı (SecretService/GKeyring/kwallet/macOS/linux*),
#      Windows backend'leri tutuldu (keyring.backends.Windows,
#      plyer.platforms.win10*). Eski core.* modül adları
#      (config/webview/widgets/rag/dialogs_lab + kök html_loader)
#      yerine v0.9 core/ yapısındaki gerçek modüller eklendi.
#   5) Yol çapraz bağlamı: PyInstaller göreli script/datas
#      yollarını SPEC DOSYASININ DİZİNİNE çözer (spec_dir).
#      Kök seviye dosyalar (app0.9.py, index.html, assets, ui,
#      latex, ...) SPECPATH'ten türetilen ROOT ile anchor'lanır.
#      dist/build/Output CWD'ye göre oluşur — build_windows.bat
#      CWD'yi labmate windows/ tutar (izole çıktı; iss'in
#      dist\LabMate\* yolu aynen çalışır).
# ============================================================

import os
from PyInstaller.utils.hooks import collect_all, collect_submodules

# Spec: labmate windows/ altındadır → repo kökü = bir üst dizin.
ROOT = os.path.abspath(os.path.join(SPECPATH, '..', '..'))

# PyQtWebEngine icin tum DLL, veri ve import'lari topla
qe_datas, qe_binaries, qe_hiddenimports = collect_all('PyQt5.QtWebEngineWidgets')
qe2_datas, qe2_binaries, qe2_hiddenimports = collect_all('PyQt5.QtWebEngine')
qwch_datas, qwch_binaries, qwch_hiddenimports = collect_all('PyQt5.QtWebChannel')
qnet_datas, qnet_binaries, qnet_hiddenimports = collect_all('PyQt5.QtNetwork')

a = Analysis(
    [os.path.join(ROOT, 'app0.9.py')],
    pathex=[],
    binaries=[],
    datas=[
        (os.path.join(ROOT, 'LabMate.png'), '.'),
        (os.path.join(ROOT, 'index.html'), '.'),
        (os.path.join(ROOT, 'assets'), 'assets'),
        (os.path.join(ROOT, 'modern_latex_editor.html'), '.'),
        (os.path.join(ROOT, 'pdfjs'), 'pdfjs'),
        # Güvenlik: Google OAuth kimlik bilgileri (credentials.json, internal_credentials.json)
        # dağıtım paketine gömülmez; kullanıcı çalışma dizininden veya ortamdan sağlanmalıdır.
        (os.path.join(ROOT, 'ui'), 'ui'),
        # v0.9 eklemeleri:
        (os.path.join(ROOT, 'latex'), 'latex'),        # LaTeX editör şablonları
        (os.path.join(ROOT, 'mic_icon.svg'), '.'),      # eski smoke log'unda eksikti
        # import.py: runtime'da importlib.import_module("import") çağrıları var.
        # analysis zaten bu modülü yakalar (PYZ'de); dosya ayrıca diske de
        # kopyalanır — diskten versiyon/tarama erişimi için güvenli olsun diye.
        (os.path.join(ROOT, 'import.py'), '.'),
    ] + qe_datas + qe2_datas + qwch_datas + qnet_datas,
    hiddenimports=[
        # Yerel modüller (kök)
        'latex_editor', 'zotero_connector', 'git_manager',
        'table_importer', 'encryption', 'labmate_engine',
        'labmate_ui', 'assistant_ui', 'ui_utils',
        'update_manager', 'mali_core', 'zero_trust', 'export_tools', 'share',
        # v0.9: kök yeni modüller
        'search_matcher', 'solution_calc', 'planner_logic', 'qr_procedure_share',
        # core paketi (dinamik import + frozen bundle) — v0.9 gerçek yapısı
        'core', 'core.theme', 'core.dialogs_common', 'core.drive', 'core.sync',
        'core.audio', 'core.monitor', 'core.revisions', 'core.backend_web',
        'core.window', 'core.panels_proje', 'core.panels_deney', 'core.file_manager',
        'core.dialogs_file', 'core.dialogs_project', 'core.dialogs_settings',
        'core.envanter_store', 'core.dialogs_run', 'core.uyeler',
        # v0.9: taşınan/yeni core modülleri (eski adlar silindi:
        # core.config, core.dialogs_lab, core.webview, core.widgets, core.rag,
        # kök html_loader → core.html_loader)
        'core.boot', 'core.comments', 'core.html_loader', 'core.lab_widgets',
        'core.metadata', 'core.onboarding', 'core.planner_share', 'core.rag_thread',
        'core.ui_kit',
        # V0.10: tüm core/* alt modülleri (event_log, schema_version, briefing,
        # briefing_providers, gs1, freezer_lineage, cihaz_store, doe_engine,
        # instrument_import, assay_analysis, live_figures, review_response,
        # coauthor_credit, vision_classic, literature_map, ai.darwin_abstract_worker vb.)
        *collect_submodules('core'),
        # Keyring (zero_trust.py) — WINDOWS backend (Linux backend'leri silindi)
        'keyring', 'keyring.backends', 'keyring.backends.Windows',
        # Google Drive
        'googleapiclient', 'googleapiclient.discovery', 'googleapiclient.http',
        'googleapiclient.errors', 'google_auth_oauthlib', 'google_auth_oauthlib.flow',
        'google.auth', 'google.auth.transport', 'google.auth.transport.requests',
        'google.oauth2', 'google.oauth2.credentials',
        # Data / AI
        'pandas', 'pandas._libs.tslibs.np_datetime',
        'scipy', 'statsmodels',
        'matplotlib', 'matplotlib.backends.backend_agg',
        'sklearn',
        'faster_whisper', 'faster_whisper.transcribe',
        'ctranslate2', 'onnxruntime', 'tokenizers',
        # Audio
        'pyaudio', 'wave',
        # Notifications (plyer — WINDOWS platformu; linux* silindi)
        'plyer', 'plyer.platforms',
        'plyer.platforms.win10', 'plyer.platforms.win10.notification',
        # PyQt5 + WebEngine (CRITICAL for dashboard)
        'PyQt5', 'PyQt5.QtCore', 'PyQt5.QtGui', 'PyQt5.QtWidgets',
        'PyQt5.QtSvg', 'PyQt5.sip',
        'PyQt5.QtWebEngineWidgets', 'PyQt5.QtWebEngine',
        'PyQt5.QtWebEngineCore', 'PyQt5.QtWebChannel',
        'PyQt5.QtNetwork',
        # psutil
        'psutil', 'psutil._pswindows',
        # Misc
        'pkg_resources.py2_warn', 'charset_normalizer',
        'dateutil', 'dateutil.parser',
    ] + qe_hiddenimports + qe2_hiddenimports + qwch_hiddenimports + qnet_hiddenimports,
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    # NOT: 'numpy' bilinçli olarak exclude edilmiyor (pandas buna ihtiyaç duyar).
    excludes=['PyQt6', 'PySide2', 'PySide6', 'tkinter'],
    noarchive=False,
    optimize=1,
)

pyz = PYZ(a.pure)

exe = EXE(
    pyz,
    a.scripts,
    [],
    exclude_binaries=True,
    name='LabMate',
    debug=False,
    bootloader_ignore_signals=False,
    strip=False,
    upx=False,  # SmartScreen/antivirüs riski — UPX kapalı
    console=False,
    icon='LabMate.ico',  # .ico ZORUNLU (png kabul edilmez); spec dizinine göre çözülür
)

coll = COLLECT(
    exe,
    a.binaries,
    a.datas,
    strip=False,
    upx=False,  # EXE ile aynı — UPX kapalı
    upx_exclude=[],
    name='LabMate',
)
