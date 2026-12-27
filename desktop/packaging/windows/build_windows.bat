@echo off
title LabMate Windows Build
REM =====================================================================
REM LabMate V0.9 Windows build betigi
REM Konum: labmate windows\
REM Cagirma: kokten "labmate windows\build_windows.bat" veya bu klasorden
REM          dogrudan cift tikla - ikisi de calisir (pushd %~dp0).
REM
REM cd mantigi: pushd %~dp0 -> her zaman betigin kendi dizinine
REM (labmate windows\) gecilir. Spec, kok dosyalari SPECPATH ile
REM anchor'ladigi icin CWD'nin nerede oldugu datas/script icin guvenlidir;
REM dist/build/Output ise CWD'ye gore olusur -> bu klasorde izole kalir
REM (LabMateSetup.iss'in dist\LabMate\* yolu aynen calisir).
REM =====================================================================
pushd "%~dp0"
if errorlevel 1 (
    echo [HATA] Dizine gecilemedi: %~dp0
    pause
    exit /b 1
)

echo ============================================
echo  LabMate Windows Build (V0.9)
echo ============================================
echo.

REM --- LabMate.ico kontrolu (EXE ikonu; spec dizininden cozulur) ---
if not exist "LabMate.ico" (
    echo [HATA] LabMate.ico bulunamadi!
    echo        Beklenen konum: %~dp0LabMate.ico
    echo        Ikon dosyasini bu klasore kopyalayin.
    echo        Not: PyInstaller Windows'ta yalnizca .ico kabul eder ^(png degil^).
    pause
    exit /b 1
)

REM --- Python secimi: varsa .venv, yoksa sistem Python ---
set "PY_CMD="
if exist "%~dp0.venv\Scripts\python.exe" (
    set "PY_CMD=%~dp0.venv\Scripts\python.exe"
    echo [OK] Sanal ortam bulundu: .venv
) else (
    where python >nul 2>nul
    if errorlevel 1 (
        echo [HATA] Python bulunamadi! Python 3.11+ kurun.
        pause
        exit /b 1
    )
    set "PY_CMD=python"
    echo [BILGI] .venv yok, sistem Python kullanilacak.
)
echo.

echo [1/5] Python surumu kontrol ediliyor (3.11+)...
"%PY_CMD%" -c "import sys; sys.exit(0 if sys.version_info >= (3, 11) else 1)"
if errorlevel 1 (
    echo [HATA] Python 3.11+ gerekli! Bulunan surum:
    "%PY_CMD%" --version
    pause
    exit /b 1
)
"%PY_CMD%" --version
echo.

REM --- .venv yoksa olustur ---
if not exist "%~dp0.venv\Scripts\python.exe" (
    echo [2/5] Sanal ortam olusturuluyor ^(.venv^)...
    python -m venv "%~dp0.venv"
    if errorlevel 1 (
        echo [HATA] Sanal ortam olusturulamadi!
        pause
        exit /b 1
    )
    set "PY_CMD=%~dp0.venv\Scripts\python.exe"
    echo [OK] .venv olusturuldu.
) else (
    echo [2/5] Sanal ortam hazir.
)
echo.

echo [3/5] Bagimliliklar yukleniyor ^(requirements.txt^)...
if not exist "requirements.txt" (
    echo [HATA] requirements.txt bulunamadi: %~dp0requirements.txt
    pause
    exit /b 1
)
"%PY_CMD%" -m pip install --upgrade pip
"%PY_CMD%" -m pip install -r requirements.txt
if errorlevel 1 (
    echo.
    echo [HATA] Bagimliliklar yuklenirken sorun olustu!
    echo        Ozellikle PyAudio hatasinda deneyin:
    echo          pip install pipwin ^&^& pipwin install pyaudio
    pause
    exit /b 1
)
echo [OK] Bagimliliklar kuruldu/guncellendi.
echo.

echo [4/5] Eski derleme artiklari temizleniyor...
if exist "build" rmdir /s /q "build"
if exist "dist" rmdir /s /q "dist"
if exist "Output" rmdir /s /q "Output"
echo [OK] Temizlendi.
echo.

echo [5/5] PyInstaller ile derleniyor...
"%PY_CMD%" -m PyInstaller --clean --noconfirm labmate_windows.spec
if errorlevel 1 (
    echo.
    echo [HATA] PyInstaller derlemesi basarisiz oldu!
    pause
    exit /b 1
)

if not exist "dist\LabMate\LabMate.exe" (
    echo [HATA] dist\LabMate\LabMate.exe olusturulamadi!
    pause
    exit /b 1
)

echo.
echo ============================================
echo  BUILD BASARILI!
echo  Exe konumu: %~dp0dist\LabMate\LabMate.exe
echo.
echo  Sonraki adim: prepare_release.bat
echo  ^(Inno Setup ile Output\LabMateSetup-V0.9.exe paketi^)
echo ============================================
echo.
popd
pause
exit /b 0
