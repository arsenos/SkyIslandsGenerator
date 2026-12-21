@echo off
rem Double-click this file to start the Hytale server with auto-restart.
rem It runs start-server.ps1 from the same folder. Any options you add
rem after the file name are passed on, for example:
rem   start-server.bat -Xmx 8G
title Hytale Server (auto-restart)
powershell.exe -NoProfile -ExecutionPolicy Bypass -File "%~dp0start-server.ps1" %*
echo.
echo The server script has ended. Press any key to close this window.
pause >nul
