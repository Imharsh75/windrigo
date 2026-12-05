@echo off
setlocal
echo ====================================================
echo   Building WindrigoPC.exe (Standalone Windows Tray)
echo ====================================================

python --version >nul 2>&1
if errorlevel 1 (
    echo [ERROR] Python 3.10+ is required on the build machine to compile WindrigoPC.exe.
    echo Once built, WindrigoPC.exe runs on ANY Windows PC with zero Python setup!
    pause
    exit /b 1
)

if not exist ".venv" (
    echo [1/3] Creating clean build environment...
    python -m venv .venv
)

call .venv\Scripts\activate.bat

echo [2/3] Installing dependencies...
pip install --upgrade pip >nul
pip install -r requirements.txt

echo [3/3] Packaging single-file WindrigoPC.exe with PyInstaller...
pyinstaller --clean --noconfirm WindrigoPC.spec

if exist "dist\WindrigoPC.exe" (
    echo.
    echo [SUCCESS] Built dist\WindrigoPC.exe!
    echo Double-click dist\WindrigoPC.exe on any Windows PC to run in the system tray.
) else (
    echo [ERROR] Build failed. Check the output above.
)
pause
