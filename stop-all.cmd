@echo off
title GlucoPilot - Stop All
cd /d "%~dp0"

rem Pure ASCII on purpose: see the note in start-all.cmd
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\stop-all.ps1"

echo.
pause
exit /b 0
