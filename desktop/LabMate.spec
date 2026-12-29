# -*- mode: python ; coding: utf-8 -*-
# LabMate Linux Build Spec — v0.9
import sys
from PyInstaller.utils.hooks import collect_submodules, collect_data_files

a = Analysis(
    ['app0.9.py'],
    pathex=[],
    binaries=[],
    datas=[
        ('LabMate.png', '.'),
        ('index.html', '.'),
        ('assets', 'assets'),
        ('modern_latex_editor.html', '.'),
        # Güvenlik: Google OAuth kimlik bilgileri (credentials.json) dağıtım paketine gömülmez;
        # kullanıcı çalışma dizininden veya ortamdan sağlanmalıdır.
        ('mic_icon.svg', '.'),
        ('share.py', '.'),
        # v0.9: modüler arayüz varlıkları
        ('ui', 'ui'),
        ('latex', 'latex'),
        ('pdfjs', 'pdfjs'),
        # v0.9: diskte versiyon tespiti (güncelleme/tarama)
        ('app0.9.py', '.'),
        ('import.py', '.'),
        ('update_manager.py', '.'),
    ],
    hiddenimports=[
        # Local modules
        'latex_editor', 'zotero_connector', 'git_manager',
        'psutil', 'mali_core',
        'table_importer', 'encryption', 'update_manager',
        'share', 'labmate_engine', 'zero_trust', 'export_tools',
        'ui_utils', 'assistant_ui', 'labmate_ui',
        'planner_logic', 'solution_calc', 'qr_procedure_share', 'search_matcher',
        'qrcode', 'PIL', 'PIL.Image',
        # v0.9: core paketi + dinamik import katmanı
        'importlib',
        'import',  # importlib.import_module("import") için top-level modül
        *collect_submodules('core'),
        # Keyring (zero_trust.py için)
        'keyring', 'keyring.backends',
        'keyring.backends.SecretService', 'keyring.backends.GKeyring',
        'keyring.backends.kwallet', 'keyring.backends.macOS',
        'keyring.backends.Windows',
        'secretstorage',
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
        # Audio
        'pyaudio', 'wave',
        # Notifications
        'plyer', 'plyer.platforms', 'plyer.platforms.linux',
        'plyer.platforms.linux.notification',
        # Misc
        'pkg_resources.py2_warn', 'charset_normalizer',
        'dateutil', 'dateutil.parser',
    ],
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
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
    upx=True,
    console=False,
    disable_windowed_traceback=False,
    argv_emulation=False,
    target_arch=None,
    codesign_identity=None,
    entitlements_file=None,
    icon='LabMate.png',
)
coll = COLLECT(
    exe,
    a.binaries,
    a.datas,
    strip=False,
    upx=True,
    upx_exclude=[],
    name='LabMate',
)
