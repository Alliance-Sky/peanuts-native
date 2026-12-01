@echo off
rem Peanuts Native's desktop builder window on Windows: double-click to open.
rem Uses scripts\bananative.bat's Python environment (set up automatically on first run).
title Peanuts Native: Desktop Builder
if not exist "%~dp0..\..\.bananative-env" if "%BANANATIVE_ENV%"=="" if "%CONDA_PREFIX%"=="" (
    if exist "%~dp0..\..\..\bananative\env\python.exe" (
        set "BANANATIVE_ENV=%~dp0..\..\..\bananative\env"
    ) else (
        where micromamba >nul 2>&1 || where mamba >nul 2>&1 || where conda >nul 2>&1 || (
            echo First-time setup: downloading Python 3.14 and packer tools ^(~400 MB^)...
            call "%~dp0..\..\scripts\bananative.bat" setup "%~dp0..\..\.."
            if errorlevel 1 (
                if "%~1"=="" pause
                exit /b %ERRORLEVEL%
            )
        )
    )
)
call "%~dp0..\..\scripts\bananative.bat" python "%~dp0peanuts_gui.py" %*
set rc=%ERRORLEVEL%
if "%~1"=="" if not %rc%==0 pause
exit /b %rc%
