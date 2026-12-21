@echo off
rem Double-click this file to set up the automatic offsite backup (every 6 hours).
rem It runs setup-offsite-backup.ps1 from the same folder and asks where the
rem backups should go. Options you add are passed on, for example:
rem   setup-offsite-backup.bat -Destination "D:\SkyIslandsBackups"
rem   setup-offsite-backup.bat -Check
rem   setup-offsite-backup.bat -Remove
title Sky Islands offsite backup setup
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0setup-offsite-backup.ps1" %*
echo.
echo Done. Press any key to close this window.
pause >nul
