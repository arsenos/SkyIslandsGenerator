@echo off
rem Pull, Merge, Backup, Build, Swap, Restart. What it does: server-scripts\pmbbsr.ps1
title PMBBSR
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0server-scripts\pmbbsr.ps1" %*
echo.
echo Press any key to close this window.
pause >nul
