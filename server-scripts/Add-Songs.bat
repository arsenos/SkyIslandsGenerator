@echo off
rem Pull #43: turns every .wav, .mp3 or .flac in the Songs folder into an .ogg the game can play, as loud as the other songs.
rem The original goes to the folder "originals" beside it. Uses the Python of C:\SkyIslandsVoice.
setlocal
set "SONGS=%~dp0"
if exist "%~dp0showtime.ps1" set "SONGS=C:\HytaleServerTest\Songs\"
set "PY=C:\SkyIslandsVoice\venv\Scripts\python.exe"
if not exist "%PY%" (echo Python is missing: %PY% & pause & exit /b 1)
"%PY%" "%~dp0add-songs.py" "%SONGS%."
echo.
echo Restart the server, then type /iadmin music in the game.
if /i not "%~1"=="nopause" pause
