@echo off
title LabMate - Windows Release Hazirlik (Inno Setup)
REM =====================================================================
REM LabMate V0.9 kurulum paketi uretici (Inno Setup 6 / ISCC.exe).
REM On kosul: build_windows.bat ile dist\LabMate\LabMate.exe uretilmis olmali.
REM ISCC.exe iki olasi kurulum yolunda aranir; LabMateSetup.iss derlenir;
REM cikti: Output\LabMateSetup-V0.9.exe (iss'in OutputDir=Output -> bu klasor).
REM =====================================================================
pushd "%~dp0"
if errorlevel 1 (
    echo [HATA] Dizine gecilemedi: %~dp0
    pause
    exit /b 1
)

echo ============================================
echo  LabMate V0.9 - Kurulum Paketi Hazirlik
echo ============================================
echo.

REM --- dist kontrolu ---
if not exist "dist\LabMate\LabMate.exe" (
    echo [HATA] dist\LabMate\LabMate.exe bulunamadi!
    echo        Once build_windows.bat ile derleme yapin.
    pause
    exit /b 1
)

REM --- LabMate.ico kontrolu (SetupIconFile) ---
if not exist "LabMate.ico" (
    echo [HATA] LabMate.ico bulunamadi: %~dp0LabMate.ico
    echo        Inno Setup ikonu bu dosyaya bakar.
    pause
    exit /b 1
)

REM --- ISCC.exe bul: iki olasi Inno Setup 6 yolu ---
set "ISCC="
if exist "C:\Program Files (x86)\Inno Setup 6\ISCC.exe" (
    set "ISCC=C:\Program Files (x86)\Inno Setup 6\ISCC.exe"
    echo [OK] ISCC bulundu: C:\Program Files ^(x86^)\Inno Setup 6
)
if not defined ISCC (
    if exist "C:\Program Files\Inno Setup 6\ISCC.exe" (
        set "ISCC=C:\Program Files\Inno Setup 6\ISCC.exe"
        echo [OK] ISCC bulundu: C:\Program Files\Inno Setup 6
    )
)
if not defined ISCC (
    echo [HATA] Inno Setup 6 bulunamadi! Denenen yollar:
    echo          C:\Program Files ^(x86^)\Inno Setup 6\ISCC.exe
    echo          C:\Program Files\Inno Setup 6\ISCC.exe
    echo        Inno Setup 6 kurun: https://jrsoftware.org/isdl.php
    pause
    exit /b 1
)
echo.

echo [1/2] LabMateSetup.iss derleniyor...
"%ISCC%" "LabMateSetup.iss"
if errorlevel 1 (
    echo.
    echo [HATA] Inno Setup derlemesi basarisiz oldu!
    pause
    exit /b 1
)

if not exist "Output\LabMateSetup-V0.9.exe" (
    echo [HATA] Output\LabMateSetup-V0.9.exe olusturulamadi!
    pause
    exit /b 1
)

echo.
echo ============================================
echo  KURULUM PAKETI HAZIR!
echo  %~dp0Output\LabMateSetup-V0.9.exe
echo ============================================
echo.
popd
pause
exit /b 0
