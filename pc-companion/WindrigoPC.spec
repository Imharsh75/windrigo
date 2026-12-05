# -*- mode: python ; coding: utf-8 -*-
# PyInstaller spec to build standalone single-file windowed WindrigoPC.exe

block_cipher = None

a = Analysis(
    ['windrigo_pc_server.py'],
    pathex=['.'],
    binaries=[],
    datas=[],
    hiddenimports=[
        'windrigo_security',
        'windrigo_udp',
        'windrigo_system',
        'pystray._win32',
        'PIL._tkinter_finder',
        'cryptography.hazmat.backends.openssl',
        'pycaw.pycaw',
        'comtypes',
        'screen_brightness_control',
        'mss.windows',
        'qrcode',
        'psutil',
        'pyperclip',
        'pyautogui',
    ],
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=[],
    win_no_prefer_redirects=False,
    win_private_assemblies=False,
    cipher=block_cipher,
    noarchive=False,
)

pyz = PYZ(a.pure, a.zipped_data, cipher=block_cipher)

exe = EXE(
    pyz,
    a.scripts,
    a.binaries,
    a.zipfiles,
    a.datas,
    [],
    name='WindrigoPC',
    debug=False,
    bootloader_ignore_signals=False,
    strip=False,
    upx=True,
    upx_exclude=[],
    runtime_tmpdir=None,
    console=False,
    disable_windowed_traceback=False,
    argv_emulation=False,
    target_arch=None,
    codesign_identity=None,
    entitlements_file=None,
)
