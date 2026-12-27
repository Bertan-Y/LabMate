# -*- mode: python ; coding: utf-8 -*-
# LabMate macOS Build Spec — v0.9 (.app Bundle)
from PyInstaller.utils.hooks import collect_submodules

a = Analysis(
    ['app0.9.py'],
    pathex=[],
    binaries=[],
    datas=[
        ('LabMate.png', '.'),
        ('LabMate.icns', '.'),
        ('index.html', '.'),
        ('assets', 'assets'),
        ('modern_latex_editor.html', '.'),
        # Security: credentials.json is NEVER bundled into distribution builds.
        ('mic_icon.svg', '.'),
        ('share.py', '.'),
        ('ui', 'ui'),
        ('latex', 'latex'),
        ('pdfjs', 'pdfjs'),
        ('app0.9.py', '.'),
        ('import.py', '.'),
        ('update_manager.py', '.'),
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
    ],
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=['PyQt6', 'PySide2', 'PySide6', 'tkinter', 'matplotlib'],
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
    icon='LabMate.icns',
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
    icon='LabMate.icns',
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
