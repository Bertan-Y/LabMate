# -*- mode: python ; coding: utf-8 -*-
# LabMate macOS Build Spec — v0.9 (.app Bundle)
import os
from PyInstaller.utils.hooks import collect_submodules

ROOT = os.path.abspath(os.path.join(SPECPATH, '..', '..'))

a = Analysis(
    [os.path.join(ROOT, 'app0.9.py')],
    pathex=[ROOT],
    binaries=[],
    datas=[
        (os.path.join(ROOT, 'LabMate.png'), '.'),
        (os.path.join(ROOT, 'LabMate.icns'), '.'),
        (os.path.join(ROOT, 'index.html'), '.'),
        (os.path.join(ROOT, 'assets'), 'assets'),
        (os.path.join(ROOT, 'modern_latex_editor.html'), '.'),
        # Security: credentials.json is NEVER bundled into distribution builds.
        (os.path.join(ROOT, 'mic_icon.svg'), '.'),
        (os.path.join(ROOT, 'share.py'), '.'),
        (os.path.join(ROOT, 'ui'), 'ui'),
        (os.path.join(ROOT, 'latex'), 'latex'),
        (os.path.join(ROOT, 'pdfjs'), 'pdfjs'),
        (os.path.join(ROOT, 'app0.9.py'), '.'),
        (os.path.join(ROOT, 'import.py'), '.'),
        (os.path.join(ROOT, 'update_manager.py'), '.'),
        (os.path.join(ROOT, 'update.md_sablonu'), '.'),
    ],
    hiddenimports=[
        'latex_editor', 'zotero_connector', 'git_manager',
        'psutil', 'mali_core',
        'table_importer', 'encryption', 'update_manager',
        'share', 'labmate_engine', 'zero_trust', 'export_tools',
        'ui_utils', 'assistant_ui', 'labmate_ui',
        'planner_logic', 'solution_calc', 'qr_procedure_share', 'search_matcher',
        'qrcode', 'PIL', 'PIL.Image',
        'importlib', 'import',
        *collect_submodules('core'),
        # Keyring (macOS Keychain)
        'keyring', 'keyring.backends', 'keyring.backends.macOS',
        # Google Drive
        'googleapiclient', 'googleapiclient.discovery', 'googleapiclient.http',
        'googleapiclient.errors', 'google_auth_oauthlib', 'google_auth_oauthlib.flow',
        'google.auth', 'google.auth.transport', 'google.auth.transport.requests',
        'google.oauth2', 'google.oauth2.credentials',
        # Data / AI / Audio
        'pandas', 'pandas._libs.tslibs.np_datetime',
        'faster_whisper', 'faster_whisper.transcribe',
        'pyaudio', 'wave',
        # Notifications
        'plyer', 'plyer.platforms', 'plyer.platforms.macosx',
        'plyer.platforms.macosx.notification',
        # Misc
        'charset_normalizer', 'dateutil', 'dateutil.parser',
        'scipy', 'statsmodels', 'matplotlib', 'matplotlib.backends.backend_agg', 'sklearn',
        'httpx', 'defusedxml', 'pypdf',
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
    upx=False,
    console=False,
    disable_windowed_traceback=False,
    argv_emulation=False,
    target_arch=None,
    codesign_identity=None,
    entitlements_file=None,
    icon=os.path.join(ROOT, 'LabMate.icns'),
)

coll = COLLECT(
    exe,
    a.binaries,
    a.datas,
    strip=False,
    upx=False,
    upx_exclude=[],
    name='LabMate',
)

app = BUNDLE(
    coll,
    name='LabMate.app',
    icon=os.path.join(ROOT, 'LabMate.icns'),
    bundle_identifier='com.labmate.desktop',
    info_plist={
        'CFBundleName': 'LabMate',
        'CFBundleDisplayName': 'LabMate',
        'CFBundleShortVersionString': '0.9.0',
        'CFBundleVersion': '0.9.0',
        'NSHighResolutionCapable': True,
        'NSMicrophoneUsageDescription': 'LabMate uses the microphone for laboratory voice notes and transcription.',
    },
)
