@echo off
title LabMate - Kaynak Mod Calistirici
REM =====================================================================
REM LabMate V0.9 kaynak (frozen olmamis) calistirici.
REM app0.9.py repo KOKUNDE oldugundan bir ust dizine gecilir (pushd).
REM Python secimi: labmate windows\.venv -> kok .venv -> kok venv -> sistem.
REM =====================================================================
pushd "%~dp0.."
if errorlevel 1 (
    echo [HATA] Repo kokune gecilemedi: %~dp0..
    pause
    exit /b 1
)

set "PY_CMD="
if exist "%~dp0.venv\Scripts\python.exe" (
    set "PY_CMD=%~dp0.venv\Scripts\python.exe"
    echo [BILGI] Sanal ortam: labmate windows\.venv
) else if exist "%~dp0..\.venv\Scripts\python.exe" (
    set "PY_CMD=%~dp0..\.venv\Scripts\python.exe"
    echo [BILGI] Sanal ortam: .venv ^(kok^)
) else if exist "%~dp0..\venv\Scripts\python.exe" (
    set "PY_CMD=%~dp0..\venv\Scripts\python.exe"
    echo [BILGI] Sanal ortam: venv ^(kok^)
) else (
    set "PY_CMD=python"
    echo [BILGI] Sanal ortam yok, sistem Python kullanilacak.
)

echo [BILGI] Calistiriliyor: app0.9.py
echo         (Uygulamayi kapatana kadar betik bekler.)
"%PY_CMD%" app0.9.py
if errorlevel 1 (
    echo.
    echo [HATA] app0.9.py hata ile cikti! ^(exit code^)
    popd
    pause
    exit /b 1
)

popd
exit /b 0
