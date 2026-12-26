@echo off
rem Merge, Backup, Build, Swap, Restart. What it does: server-scripts\mbbsr.ps1
title MBBSR
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0server-scripts\mbbsr.ps1" %*
echo.
echo Press any key to close this window.
pause >nul
