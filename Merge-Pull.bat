@echo off
rem ====================================================================
rem  MERGE PULL
rem  1. Lists the pulls on GitHub (branches pull-N) and whether each is in main.
rem  2. You type a pull's number. It is checked out here, built and tested.
rem  3. If all passes, its pull request is merged on GitHub. You must type MERGE.
rem  4. This folder is updated to main.
rem  5. You are asked whether to install the new jar with the update tool.
rem  Needs: git, the GitHub CLI (gh, logged in) and JDK 25. It stops at the first problem.
rem  To test without GitHub or the server: set UPDATE_TOOL to a stand-in, and put a stand-in gh first on PATH.
rem ====================================================================
setlocal EnableDelayedExpansion
title Merge Pull
pushd "%~dp0"

echo.
echo  MERGE PULL
echo  ==========
where git >nul 2>&1
if errorlevel 1 (
  echo git is not installed.
  goto fail
)
for /f "delims=" %%B in ('git rev-parse --abbrev-ref HEAD') do set "ORIG=%%B"
echo.
echo Asking GitHub for the latest pulls...
git fetch --prune -q origin
if errorlevel 1 (
  echo Could not reach GitHub. Check the internet and try again.
  goto fail
)
echo.
echo   Pull        Last change   In main?   Last commit
for /f "tokens=1,2* delims=|" %%A in ('git for-each-ref --sort=refname --format="%%(refname:lstrip=3)|%%(committerdate:short)|%%(subject)" refs/remotes/origin/pull-*') do call :showpull "%%A" "%%B" "%%C"

:ask
echo.
set "PULL="
set /p "PULL=Which pull do you want to merge? Type its number (Enter = quit): "
if not defined PULL if defined NO_INSTALL goto fail
if not defined PULL goto done
echo %PULL%| findstr /r /x "[0-9][0-9]*" >nul
if errorlevel 1 (
  echo Type a number, like 22.
  goto ask
)
git show-ref --verify --quiet refs/remotes/origin/pull-%PULL%
if errorlevel 1 (
  echo There is no pull-%PULL% on GitHub. Look at the list above.
  goto ask
)
git merge-base --is-ancestor origin/pull-%PULL% origin/main >nul 2>&1
if not errorlevel 1 (
  echo Pull %PULL% is already in main. Nothing to do.
  goto done
)

set "DIRTY="
for /f "delims=" %%S in ('git status --porcelain --untracked-files^=no') do set "DIRTY=1"
if defined DIRTY (
  echo This folder has changes that are not committed. Commit or stash them first.
  goto fail
)

echo.
echo Checking out pull-%PULL% here...
git checkout -q pull-%PULL% 2>nul
if errorlevel 1 git checkout -q -b pull-%PULL% --track origin/pull-%PULL%
if errorlevel 1 (
  echo Could not check out pull-%PULL%.
  goto fail
)
git merge -q --ff-only origin/pull-%PULL%
if errorlevel 1 (
  echo Your local pull-%PULL% is not the same as on GitHub. Look at it first. Nothing was changed.
  goto restore
)

echo.
call :findjdk
if errorlevel 1 goto restore
echo Building pull %PULL%. This takes a minute or two...
if not exist build mkdir build
call .\gradlew.bat -q build < nul > build\merge-pull-build.log 2>&1
if errorlevel 1 (
  echo BUILD FAILED. Nothing was merged. The errors, and the full log:
  findstr /i /c:"error" build\merge-pull-build.log
  echo Full log: build\merge-pull-build.log
  goto restore
)
echo Build passed.
rem The jar of THIS pull, read before switching branches: its version is the one that is installed.
set "VER="
for /f "tokens=2 delims='" %%V in ('findstr /b "version" build.gradle') do set "VER=%%V"
set "JAR=build\libs\SkyIslandsGenerator-%VER%.jar"
if not exist "%JAR%" (
  echo The build did not make %JAR%. Nothing was merged.
  goto restore
)
rem The tests of all pulls so far are in the pull-22 folder.
set "TESTS=tools\pull-%PULL%-tests\run-all.bat"
if not exist "%TESTS%" set "TESTS=tools\pull-22-tests\run-all.bat"
if exist "%TESTS%" (
  echo Running the tests...
  call "%TESTS%"
  if errorlevel 1 (
    echo TESTS FAILED. Nothing was merged. The lines above say which.
    goto restore
  )
) else (
  echo There is no test folder. Only the build was checked.
)

rem A window that was open before gh was installed doesn't know its name yet.
where gh >nul 2>&1
if errorlevel 1 if exist "%ProgramFiles%\GitHub CLI\gh.exe" set "PATH=%PATH%;%ProgramFiles%\GitHub CLI"
where gh >nul 2>&1
if errorlevel 1 (
  echo The GitHub CLI ^(gh^) is not installed. Install it with: winget install --id GitHub.cli
  echo Then run: gh auth login
  goto restore
)
set "PR="
for /f "delims=" %%P in ('gh pr list --head pull-%PULL% --state open --json number --jq ".[0].number" 2^>nul') do set "PR=%%P"
if "%PR%"=="null" set "PR="
if not defined PR (
  echo.
  echo There is no open pull request for pull-%PULL% on GitHub.
  set "MAKE="
  set /p "MAKE=Open one now, from pull-%PULL% into main? (y/N): "
  if /i not "!MAKE!"=="y" goto restore
  if exist "PULL-%PULL%-REPORT.md" (
    call gh pr create --base main --head pull-%PULL% --title "Pull #%PULL%" --body-file "PULL-%PULL%-REPORT.md"
  ) else (
    call gh pr create --base main --head pull-%PULL% --title "Pull #%PULL%" --fill
  )
  if errorlevel 1 (
    echo Could not open the pull request.
    goto restore
  )
  for /f "delims=" %%P in ('gh pr list --head pull-%PULL% --state open --json number --jq ".[0].number" 2^>nul') do set "PR=%%P"
  if "!PR!"=="null" set "PR="
)
if not defined PR (
  echo GitHub did not show a pull request for pull-%PULL%. Nothing was merged.
  goto restore
)
if not "%PR%"=="%PULL%" (
  echo GitHub gave this pull the number PR #%PR%. The rule is Pull N = PR #N, so nothing will be merged.
  echo Fix the number on GitHub first, then run this again.
  goto restore
)

echo.
echo Pull %PULL% passed the build and the tests. Its pull request is PR #%PR%.
set "OK="
set /p "OK=Type MERGE to merge PR #%PR% into main on GitHub now (anything else = stop): "
if not "!OK!"=="MERGE" (
  echo Not merged.
  goto restore
)
call gh pr merge %PR% --merge
if errorlevel 1 (
  echo GitHub did not merge PR #%PR%. Open it on GitHub to see why. Nothing else was changed.
  goto restore
)
echo Merged PR #%PR% into main.

rem Update main first, then switch: an old main may not have this file yet, and a batch file can't lose itself halfway.
git fetch -q origin main:main
if errorlevel 1 (
  echo Merged, but main could not be updated here. Run: git checkout main, then git pull origin main
  goto done
)
git checkout -q main
if errorlevel 1 (
  echo Merged, but this folder could not switch to main. Run: git checkout main
  goto done
)
echo This folder is on main now, with pull %PULL% in it.

rem Showtime.bat makes a backup first, then installs.
if defined NO_INSTALL goto done

set "TOOL="
if defined UPDATE_TOOL set "TOOL=%UPDATE_TOOL%"
if not defined TOOL if exist "%USERPROFILE%\OneDrive\Desktop\Update-Hytale-Mod.bat" set "TOOL=%USERPROFILE%\OneDrive\Desktop\Update-Hytale-Mod.bat"
if not defined TOOL if exist "%USERPROFILE%\Desktop\Update-Hytale-Mod.bat" set "TOOL=%USERPROFILE%\Desktop\Update-Hytale-Mod.bat"
if not defined TOOL if exist "C:\HytaleServerTest\Notes And Stuff\Update-Hytale-Mod.bat" set "TOOL=C:\HytaleServerTest\Notes And Stuff\Update-Hytale-Mod.bat"
echo.
set "INST="
set /p "INST=Install the new jar on your server now with the update tool? (y/N): "
if /i not "!INST!"=="y" goto done
if not defined TOOL (
  echo The update tool was not found. Put Update-Hytale-Mod.bat on your Desktop and run this again.
  goto done
)
if not exist "%JAR%" (
  echo The jar is missing: %JAR%
  goto done
)
echo The update tool uses the server folder set inside it.
call "%TOOL%" "%CD%\%JAR%"
goto done

:restore
if defined ORIG if not "%ORIG%"=="HEAD" git checkout -q "%ORIG%" 2>nul
:fail
echo.
echo Stopped. Nothing was merged.
popd
endlocal
exit /b 1

:done
echo.
popd
endlocal
exit /b 0

:showpull
git merge-base --is-ancestor origin/%~1 origin/main >nul 2>&1
if errorlevel 1 (set "M=no ") else (set "M=yes")
echo   %~1   %~2   %M%         %~3
exit /b 0

:findjdk
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javac.exe" exit /b 0
for /d %%J in ("%USERPROFILE%\.jdks\openjdk-25*") do set "JAVA_HOME=%%~fJ"
if defined JAVA_HOME exit /b 0
echo Java 25 ^(JDK^) was not found. Set JAVA_HOME to a JDK 25 folder.
exit /b 1
