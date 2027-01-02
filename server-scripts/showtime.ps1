<#
    showtime.ps1  -  Code, Merge, Backup, Build, Swap, Restart. Claude reads the list, codes and tests before. Double-click Showtime.bat in the project folder.

      1. Pull + Merge   Merge-Pull.bat: you pick a pull, it is built and tested, then merged on GitHub (you type MERGE).
      2. Backup         world, mods and settings of the server, as one zip in C:\HytaleBackups\manual.
      3. Build + Swap   Update-Hytale-Mod.bat: builds this folder and puts the new mod on the server.
      4. Restart        starts the server, waits until it is ready and reads its log.

    A server that is already running is stopped first by typing "stop" in its window, so the world is saved. It is never
    killed: if it doesn't stop within 3 minutes, nothing is changed. If the new mod doesn't start, the old one is put back.

    Settings:
      -ServerDir   server folder                          (default C:\HytaleServerTest)
      -BackupDir   where the backup goes                  (default C:\HytaleBackups\manual)
      -UpdateTool  the build and swap tool                (default <ServerDir>\Notes And Stuff\Update-Hytale-Mod.bat)
      -NoMerge     skip step 1: install what is in this folder now
      -Yes         don't ask before stopping a running server
#>
param(
    [string]$ServerDir = 'C:\HytaleServerTest',
    [string]$BackupDir = 'C:\HytaleBackups\manual',
    [string]$UpdateTool = '',
    [string]$Java = "$env:LOCALAPPDATA\Programs\IntelliJ IDEA\jbr\bin\java.exe",
    [string]$ServerArgs = '--assets Assets.zip --backup --backup-dir C:\HytaleBackups\auto --backup-frequency 60 --backup-max-count 12',
    [switch]$NoMerge,
    [switch]$Yes
)
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
$mods = Join-Path $ServerDir 'mods'
if (-not $UpdateTool) { $UpdateTool = Join-Path $ServerDir 'Notes And Stuff\Update-Hytale-Mod.bat' }

function Say([string]$Text, [string]$Color = 'Gray') { Write-Host $Text -ForegroundColor $Color }
function Stop-Here([string]$Text) { Say ''; Say "STOPPED: $Text" Red; exit 1 }

# The java of THIS server folder only: a server in another folder is left alone.
function Get-Server {
    @(Get-CimInstance Win32_Process -Filter "Name LIKE 'java%'" | Where-Object { $_.CommandLine -match 'HytaleServer\.jar' } | Where-Object {
        $lock = @(Get-ChildItem (Join-Path $ServerDir 'universe\worlds\*\db\LOCK') -ErrorAction SilentlyContinue)
        @($lock | Where-Object { try { $f = [IO.File]::Open($_.FullName, 'Open', 'ReadWrite', 'None'); $f.Close(); $false } catch { $true } }).Count -gt 0
    })
}
function Get-ModJar { @(Get-ChildItem -LiteralPath $mods -File -Filter 'SkyIslandsGenerator-*.jar') }
function Get-NewLog([datetime]$Since) {
    Get-ChildItem (Join-Path $ServerDir 'logs') -File -Filter '*server.log' | Where-Object { $_.CreationTime -ge $Since } | Sort-Object CreationTime | Select-Object -Last 1
}

# Starts the server in its own window and waits. Answers whether this version of the mod runs.
function Start-Server([string]$Version) {
    $since = (Get-Date).AddSeconds(-2)
    Start-Process cmd.exe -WorkingDirectory $ServerDir -ArgumentList '/k', "title Hytale Server && `"$Java`" -jar HytaleServer.jar $ServerArgs"
    $end = (Get-Date).AddMinutes(4)
    while ((Get-Date) -lt $end) {
        Start-Sleep 3
        $log = Get-NewLog $since
        if (-not $log) { continue }
        $script:LogFile = $log.FullName
        $running = Select-String -LiteralPath $log.FullName -SimpleMatch "SkyIslandsGenerator $Version (" | Where-Object { $_.Line -match 'is running' }
        # the mod says it runs before the server is ready, so ready without that line = the mod didn't load
        if (Select-String -LiteralPath $log.FullName -Pattern 'Universe ready!' -Quiet) { return [bool]$running }
        if (Select-String -LiteralPath $log.FullName -Pattern 'Shutdown completed!' -Quiet) { return $false }
    }
    return $false
}
function Stop-Server {
    foreach ($p in Get-Server) {
        $typer = Join-Path $PSScriptRoot 'server-console.ps1'
        foreach ($text in '""', 'stop') {
            $t = Start-Process powershell -ArgumentList '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', "`"$typer`"", '-TargetPid', "$($p.ProcessId)", '-Text', $text -WindowStyle Hidden -Wait -PassThru
            Start-Sleep -Milliseconds 700
        }
        if ($t.ExitCode -ne 0) { return $false }
        $end = (Get-Date).AddMinutes(3)
        while ((Get-Process -Id $p.ProcessId -ErrorAction SilentlyContinue) -and (Get-Date) -lt $end) { Start-Sleep 1 }
        if (Get-Process -Id $p.ProcessId -ErrorAction SilentlyContinue) { return $false }
        # the server is gone: close its empty window
        Get-CimInstance Win32_Process -Filter "ProcessId=$($p.ParentProcessId)" | Where-Object { $_.Name -eq 'cmd.exe' -and $_.CommandLine -match 'HytaleServer\.jar' } |
            ForEach-Object { Stop-Process -Id $_.ProcessId -ErrorAction SilentlyContinue }
    }
    return $true
}

foreach ($f in $mods, $UpdateTool, $Java) { if (-not (Test-Path -LiteralPath $f)) { Stop-Here "I can't find $f. Nothing was changed." } }

# --- 1. Pull and merge ---
if (-not $NoMerge) {
    Say '1. Pull and merge' Cyan
    $env:NO_INSTALL = '1'
    $env:SHOWTIME_REPO = $repo
    & cmd.exe /d /c 'call "%SHOWTIME_REPO%\Merge-Pull.bat"'
    if ($LASTEXITCODE -ne 0) { Stop-Here 'The pull was not merged. The server was not touched.' }
    $here = & git -C $repo rev-parse --abbrev-ref HEAD
    if ($here -ne 'main' -or (& git -C $repo rev-parse HEAD) -ne (& git -C $repo rev-parse origin/main)) {
        Stop-Here 'This folder is not on the newest main. In GitHub Desktop, pick main and press Pull, then run this again. The server was not touched.'
    }
}
$version = [regex]::Match([IO.File]::ReadAllText("$repo\build.gradle"), "(?m)^version\s*=?\s*'([^']+)'").Groups[1].Value
if (-not $version) { Stop-Here "I can't read the version in build.gradle. The server was not touched." }
Say "This folder has version $version." Green

# --- Stop a running server ---
if (@(Get-Server).Count) {
    Say 'The server is running. Players on it will be sent out while it restarts.' Yellow
    if (-not $Yes -and (Read-Host 'Type RESTART to go on (anything else = stop here)') -cne 'RESTART') { Stop-Here 'The server keeps running, with the old mod.' }
    if (-not (Stop-Server)) { Stop-Here 'The server did not stop. Type  stop  in its window, then run this again. Nothing was changed.' }
    Say 'The server is off, its world is saved.' Green
}

# --- 2. Backup ---
Say '2. Backup' Cyan
New-Item -ItemType Directory -Path $BackupDir -Force | Out-Null
$zip = Join-Path $BackupDir ("before-$version-" + (Get-Date -Format 'yyyy-MM-dd_HHmmss') + '.zip')
$what = @('universe', 'mods', 'config.json', 'permissions.json', 'bans.json', 'whitelist.json' | Where-Object { Test-Path -LiteralPath (Join-Path $ServerDir $_) })
& "$env:SystemRoot\System32\tar.exe" -a -c -f $zip -C $ServerDir $what
if ($LASTEXITCODE -ne 0) { Stop-Here "The backup failed. The mod was not changed." }
$inZip = @(& "$env:SystemRoot\System32\tar.exe" -t -f $zip | Where-Object { $_ -notmatch '/$' }).Count
$onDisk = 0
foreach ($w in $what) { $i = Get-Item -LiteralPath (Join-Path $ServerDir $w); if ($i.PSIsContainer) { $onDisk += @(Get-ChildItem -LiteralPath $i.FullName -Recurse -File -Force).Count } else { $onDisk++ } }
if ($inZip -ne $onDisk) { Stop-Here "The backup has $inZip files, the server has $onDisk. The mod was not changed." }
Say ("Backup: $zip ($inZip files, {0:N0} MB)" -f ((Get-Item -LiteralPath $zip).Length / 1MB)) Green

# --- 3. Build and swap ---
Say '3. Build and swap' Cyan
$before = @(Get-ModJar)
$safe = Join-Path $env:TEMP ('showtime-' + (Get-Date -Format 'yyyyMMddHHmmss'))
New-Item -ItemType Directory -Path $safe | Out-Null
$before | Copy-Item -Destination $safe
# by name, so spaces in a path do no harm
$env:SHOWTIME_TOOL = $UpdateTool
$env:SHOWTIME_REPO = $repo
& cmd.exe /d /c 'call "%SHOWTIME_TOOL%" "%SHOWTIME_REPO%" < nul'
$now = @(Get-ModJar)
if ($now.Count -ne 1 -or $now[0].Name -ne "SkyIslandsGenerator-$version.jar") { Stop-Here "The swap did not work: the server has $(@($now | ForEach-Object Name) -join ', '). The server is off. The backup is $zip" }

# --- 4. Restart ---
Say '4. Start the server' Cyan
if (Start-Server $version) {
    Say "The server is up with SkyIslandsGenerator $version." Green
    $bad = @(Select-String -LiteralPath $LogFile -Pattern 'SEVERE|Exception' | Where-Object { $_.Line -notmatch 'Reallocate|targeting a' })
    Say "Errors in the log: $($bad.Count)   ($LogFile)"
    $bad | Select-Object -First 5 | ForEach-Object { Say "  $($_.Line)" Yellow }
    Remove-Item -LiteralPath $safe -Recurse -Force
    exit 0
}
Say "Version $version did not start. Log: $LogFile" Red
if (-not (Stop-Server)) { Stop-Here "I could not stop it. Type  stop  in its window. The old mod is in $safe, the backup is $zip" }
Remove-Item -LiteralPath $now[0].FullName -Force
Get-ChildItem -LiteralPath $safe -File | Copy-Item -Destination $mods
$old = [regex]::Match([string]$before[0].Name, '-(\d[\d.]*)\.jar$').Groups[1].Value
if (Start-Server $old) { Stop-Here "The old mod ($old) is back and the server runs with it. Show Claude this log: $LogFile" }
Stop-Here "The old mod ($old) is back, but the server did not start. The backup is $zip"
