@echo off
rem Showtime: Read, Code, Test, Merge, Backup, Build, Swap, Restart, Check. Claude reads the list, codes and tests before this file runs. What it does: server-scripts\showtime.ps1
title Showtime
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0server-scripts\showtime.ps1" %*
echo.
echo Press any key to close this window.
pause >nul
