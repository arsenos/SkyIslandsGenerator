@echo off
rem Code, Merge, Backup, Build, Swap, Restart. Claude does the C (the code) before this file runs. What it does: server-scripts\cmbbsr.ps1
title CMBBSR
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0server-scripts\cmbbsr.ps1" %*
echo.
echo Press any key to close this window.
pause >nul
