@echo off
rem Double-click to set up the gentle quick backup (every 15 minutes, keeps the last 3 hours).
rem Options are passed on, for example:
rem   setup-frequent-backup.bat -Check
rem   setup-frequent-backup.bat -Remove
rem   setup-frequent-backup.bat -Slots 16
title Sky Islands quick backup setup
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0setup-frequent-backup.ps1" %*
echo.
echo Done. Press any key to close this window.
pause >nul
