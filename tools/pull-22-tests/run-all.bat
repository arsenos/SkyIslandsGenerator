@echo off
rem Runs the plain-Java tests of Pull #22 (no server needed). Run "gradlew build" first, so build\classes exists.
rem One PASS or FAIL line per test. Exit code 0 when all pass, 1 otherwise. Output of each test: build\pull22-tests\<name>.txt
setlocal EnableDelayedExpansion
pushd "%~dp0..\.."
if errorlevel 1 exit /b 1
set "JDK="
if defined JAVA_HOME if exist "%JAVA_HOME%\bin\javac.exe" set "JDK=%JAVA_HOME%"
if not defined JDK for /d %%J in ("%USERPROFILE%\.jdks\openjdk-25*") do set "JDK=%%~fJ"
if not defined JDK (
  echo Java 25 ^(JDK^) not found. Set JAVA_HOME to a JDK 25 folder.
  popd & exit /b 1
)
if not exist build\classes\java\main (
  echo build\classes is missing. Run gradlew build first.
  popd & exit /b 1
)
set "OUT=build\pull22-tests"
if exist "%OUT%" rmdir /s /q "%OUT%"
mkdir "%OUT%"
"%JDK%\bin\javac.exe" -encoding UTF-8 -cp "build\classes\java\main;libs\HytaleServer.jar" -d "%OUT%" tools\pull-22-tests\*.java
if errorlevel 1 (
  echo The test code does not compile.
  popd & exit /b 1
)
set "CP=%OUT%;build\classes\java\main;build\resources\main;libs\HytaleServer.jar"
set "FAILED=0"
set "N=0"
for %%T in (com.skyislands.social.DiscordTest com.skyislands.cards.CardsTest com.skyislands.cards.PicturesTest RandomizeTest com.skyislands.moderation.ModTimeTest com.skyislands.market.MarketMoneyTest com.skyislands.moderation.ModMuteTest AssetsTest com.skyislands.command.CommandsTest com.skyislands.social.FrenchTest com.skyislands.portals.LogicTest com.skyislands.worldgen.TerrainTest com.skyislands.checklist.ChecklistTest MenuFrenchTest com.skyislands.social.NextMenuTest com.skyislands.social.BorderTest com.skyislands.command.GuideTest com.skyislands.ride.HopTest com.skyislands.film.FilmTest com.skyislands.music.LoudnessTest com.skyislands.music.TurnsTest com.skyislands.prompts.PromptsTest com.skyislands.social.ChatKeysTest com.skyislands.social.ChatTabsTest com.skyislands.moderation.SwitchTest com.skyislands.hub.SpotsTest ShipTest) do (
for %%T in (com.skyislands.social.DiscordTest com.skyislands.cards.CardsTest com.skyislands.cards.PicturesTest RandomizeTest com.skyislands.moderation.ModTimeTest com.skyislands.market.MarketMoneyTest com.skyislands.moderation.ModMuteTest AssetsTest com.skyislands.command.CommandsTest com.skyislands.social.FrenchTest com.skyislands.portals.LogicTest com.skyislands.worldgen.TerrainTest com.skyislands.checklist.ChecklistTest MenuFrenchTest com.skyislands.social.NextMenuTest com.skyislands.social.BorderTest com.skyislands.command.GuideTest com.skyislands.ride.HopTest com.skyislands.film.FilmTest com.skyislands.music.LoudnessTest com.skyislands.music.TurnsTest com.skyislands.prompts.PromptsTest com.skyislands.pads.TravelPlanTest com.skyislands.pads.PadPlanTest com.skyislands.command.TopicsTest com.skyislands.command.ServerSettingsTest com.skyislands.command.KeyGateTest com.skyislands.progress.FounderTest com.skyislands.autotest.AutoScriptTest com.skyislands.social.ChatKeysTest com.skyislands.social.ChatTabsTest com.skyislands.moderation.SwitchTest com.skyislands.hub.SpotsTest ShipTest) do (
for %%T in (com.skyislands.social.DiscordTest com.skyislands.cards.CardsTest com.skyislands.cards.PicturesTest RandomizeTest com.skyislands.moderation.ModTimeTest com.skyislands.market.MarketMoneyTest com.skyislands.moderation.ModMuteTest AssetsTest com.skyislands.command.CommandsTest com.skyislands.social.FrenchTest com.skyislands.portals.LogicTest com.skyislands.worldgen.TerrainTest com.skyislands.checklist.ChecklistTest MenuFrenchTest com.skyislands.social.NextMenuTest com.skyislands.social.BorderTest com.skyislands.command.GuideTest com.skyislands.ride.HopTest com.skyislands.film.FilmTest com.skyislands.music.LoudnessTest com.skyislands.music.TurnsTest com.skyislands.prompts.PromptsTest com.skyislands.pads.TravelPlanTest com.skyislands.pads.PadPlanTest com.skyislands.command.TopicsTest com.skyislands.command.ServerSettingsTest com.skyislands.command.KeyGateTest com.skyislands.progress.FounderTest com.skyislands.vote.VoteRulesTest com.skyislands.progress.FairRulesTest com.skyislands.autotest.AutoScriptTest com.skyislands.social.ChatKeysTest com.skyislands.social.ChatTabsTest com.skyislands.moderation.SwitchTest com.skyislands.hub.SpotsTest ShipTest) do (
  set /a N+=1
  "%JDK%\bin\java.exe" -cp "!CP!" %%T > "%OUT%\%%T.txt" 2>&1
  set "RC=!ERRORLEVEL!"
  findstr /b /c:"FAIL" "%OUT%\%%T.txt" >nul && set "RC=1"
  if "!RC!"=="0" (
    echo PASS  %%T
  ) else (
    echo FAIL  %%T  - see %OUT%\%%T.txt
    set /a FAILED+=1
  )
)
echo.
if "!FAILED!"=="0" (
  echo ALL PASSED: !N! tests.
  popd & exit /b 0
)
echo FAILED: !FAILED! of !N! tests.
popd & exit /b 1
