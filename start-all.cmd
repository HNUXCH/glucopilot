@echo off
title GlucoPilot - Start All
cd /d "%~dp0"

rem All user-facing text is produced by the PowerShell script (UTF-8 with BOM),
rem so this file stays pure ASCII. Mixing non-ASCII bytes with "chcp" inside a
rem .cmd makes cmd.exe resume parsing at the wrong byte offset and execute
rem fragments such as "-NoProfile" as commands.

powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\start-all.ps1" -Open

if errorlevel 1 (
    echo.
    echo  [FAILED] see the messages above, or check .build\logs\
    echo.
    pause
    exit /b 1
)

rem Services are already running hidden in the background; this window can close.
rem "ping" is used as the delay because "timeout" fails when stdin is redirected.
ping -n 4 127.0.0.1 >nul 2>&1
exit /b 0
