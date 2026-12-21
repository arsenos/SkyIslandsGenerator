<#
    start-server.ps1  -  Starts the Hytale server and restarts it if it crashes.

    How to use it:
      Double-click start-server.bat (it runs this script for you).
      The server runs in this same window, so you can type server commands
      here as usual (for example: stop).

    What it does:
      - Refuses to start if a Hytale server is already running (two servers
        on the same world can damage it).
      - Starts the server and waits for it to close.
      - If you typed "stop" and the server closed normally (exit code 0),
        the script ends.
      - If the plugin's daily restart stopped it (it leaves restart.flag in the
        server folder), the script starts it again after 5 seconds.
      - If the server crashed (any other exit code), it writes a line to
        <ServerDir>\logs\restarts.log, waits 10 seconds and starts it again.
        During those 10 seconds you can press Q to cancel the restart.
      - If the server crashes 5 times within 10 minutes, it gives up, because
        something is badly wrong and restarting again will not fix it.

    Settings you can change (when running from a terminal):
      -ServerDir  folder that holds HytaleServer.jar   (default C:\HytaleServerTest)
      -Java       path to java.exe                     (default: IntelliJ's java,
                                                         or "java" if that is missing)
      -Xmx        most memory the server may use       (default 6G)
      -ExtraArgs  extra server options, as one string  (default: none)

    Example:
      .\start-server.ps1 -ServerDir 'D:\MyServer' -Xmx '8G'
#>
param(
    [string]$ServerDir = 'C:\HytaleServerTest',
    [string]$Java = 'C:\Users\arsen\AppData\Local\Programs\IntelliJ IDEA\jbr\bin\java.exe',
    [string]$Xmx = '6G',
    [string]$ExtraArgs = ''
)

# Keep going after small errors; we check for problems ourselves.
$ErrorActionPreference = 'Continue'

# --- Crash limit settings -------------------------------------------------
$MaxCrashes      = 5    # give up after this many crashes...
$CrashWindowMins = 10   # ...within this many minutes
$RestartDelaySec = 10   # wait this long before restarting

# --- Helper: write a timestamped line to the screen and to restarts.log ---
$LogDir  = Join-Path $ServerDir 'logs'
$LogFile = Join-Path $LogDir 'restarts.log'
function Write-RestartLog([string]$Message) {
    $line = '{0}  {1}' -f (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'), $Message
    Write-Host $line -ForegroundColor Yellow
    try {
        if (-not (Test-Path $LogDir)) { New-Item -ItemType Directory -Path $LogDir -Force | Out-Null }
        Add-Content -Path $LogFile -Value $line
    } catch {
        Write-Host "(Could not write to $LogFile : $($_.Exception.Message))" -ForegroundColor DarkYellow
    }
}

# --- Helper: find any running Hytale server java process ------------------
function Get-RunningServer {
    @(Get-CimInstance Win32_Process -Filter "Name LIKE 'java%'" -ErrorAction SilentlyContinue |
        Where-Object { $_.CommandLine -match 'HytaleServer\.jar' })
}

# --- Check the server folder ----------------------------------------------
if (-not (Test-Path (Join-Path $ServerDir 'HytaleServer.jar'))) {
    Write-Host "HytaleServer.jar was not found in $ServerDir" -ForegroundColor Red
    Write-Host "Check the -ServerDir setting at the top of this script." -ForegroundColor Red
    exit 1
}
if (-not (Test-Path (Join-Path $ServerDir 'Assets.zip'))) {
    Write-Host "Assets.zip was not found in $ServerDir" -ForegroundColor Red
    exit 1
}

# --- Find Java -------------------------------------------------------------
# Use the given java.exe if it exists; otherwise fall back to "java" on PATH.
if (-not (Test-Path $Java)) {
    Write-Host "Java not found at: $Java" -ForegroundColor DarkYellow
    $onPath = Get-Command 'java' -ErrorAction SilentlyContinue
    if ($onPath) {
        $Java = $onPath.Path
        Write-Host "Using java from PATH instead: $Java" -ForegroundColor DarkYellow
    } else {
        Write-Host "No java found on PATH either. Install Java or pass -Java 'C:\path\to\java.exe'." -ForegroundColor Red
        exit 1
    }
}

# --- Refuse to start a second server --------------------------------------
$already = Get-RunningServer
if ($already.Count -gt 0) {
    Write-Host "A Hytale server is already running (process id: $(($already | ForEach-Object { $_.ProcessId }) -join ', '))." -ForegroundColor Red
    Write-Host "Not starting another one. Stop the running server first (type 'stop' in its window)." -ForegroundColor Red
    exit 1
}

# --- Build the java command line ------------------------------------------
$javaArgs = @("-Xmx$Xmx", '-jar', 'HytaleServer.jar', '--assets', 'Assets.zip')
if ($ExtraArgs.Trim()) {
    # Split the extra options on spaces. (Options that themselves contain
    # spaces are not supported here.)
    $javaArgs += @($ExtraArgs.Trim() -split '\s+' | Where-Object { $_ })
}

# Exit codes that mean "someone closed it on purpose" (Ctrl+C / window close)
$ManualStopCodes = @(130, -1073741510, 3221225786)

# Times of recent crashes, used for the "5 crashes in 10 minutes" rule.
$crashTimes = New-Object System.Collections.ArrayList

Set-Location -Path $ServerDir
$Host.UI.RawUI.WindowTitle = 'Hytale Server (auto-restart)'

while ($true) {
    Write-Host ''
    Write-Host ('=' * 70) -ForegroundColor Cyan
    Write-Host ("Starting Hytale server at {0}" -f (Get-Date -Format 'yyyy-MM-dd HH:mm:ss')) -ForegroundColor Cyan
    Write-Host ("  folder: $ServerDir") -ForegroundColor Cyan
    Write-Host ("  java:   $Java $($javaArgs -join ' ')") -ForegroundColor Cyan
    Write-Host "Type 'stop' to shut the server down normally." -ForegroundColor Cyan
    Write-Host ('=' * 70) -ForegroundColor Cyan

    # Run the server in THIS window and wait until it closes.
    $exitCode = $null
    try {
        & $Java @javaArgs
        $exitCode = $LASTEXITCODE
    } catch {
        Write-RestartLog "Could not start java: $($_.Exception.Message)"
        exit 1
    }

    # Batch 11: the plugin's daily restart writes restart.flag before stopping. Start again right away.
    $flag = Join-Path $ServerDir 'restart.flag'
    if ($exitCode -eq 0 -and (Test-Path $flag)) {
        Remove-Item $flag -Force -ErrorAction SilentlyContinue
        Write-RestartLog 'Planned daily restart: starting the server again.'
        Start-Sleep -Seconds 5
        continue
    }

    # 0 = normal shutdown (you typed stop). We are done.
    if ($exitCode -eq 0) {
        Write-Host ''
        Write-Host 'Server stopped normally. Not restarting.' -ForegroundColor Green
        break
    }

    if ($ManualStopCodes -contains $exitCode) {
        Write-Host ''
        Write-Host "Server was closed by hand (exit code $exitCode). Not restarting." -ForegroundColor Green
        break
    }

    # Anything else counts as a crash.
    Write-RestartLog "Server exited with code $exitCode (crash)."

    # Forget crashes older than the time window, then count the rest.
    $now = Get-Date
    [void]$crashTimes.Add($now)
    $recent = @($crashTimes | Where-Object { ($now - $_).TotalMinutes -le $CrashWindowMins })
    $crashTimes.Clear()
    foreach ($t in $recent) { [void]$crashTimes.Add($t) }

    if ($crashTimes.Count -ge $MaxCrashes) {
        Write-RestartLog "Server crashed $($crashTimes.Count) times in $CrashWindowMins minutes. Giving up; not restarting."
        Write-Host ''
        Write-Host '*****************************************************************' -ForegroundColor Red
        Write-Host "  The server keeps crashing ($MaxCrashes times in $CrashWindowMins minutes)." -ForegroundColor Red
        Write-Host '  Auto-restart has been turned off so it does not loop forever.' -ForegroundColor Red
        Write-Host "  Look at the newest file in $LogDir to see why," -ForegroundColor Red
        Write-Host '  fix the problem, then start the server again.' -ForegroundColor Red
        Write-Host '*****************************************************************' -ForegroundColor Red
        exit 1
    }

    # Wait before restarting. Press Q during the countdown to cancel.
    Write-Host ''
    Write-Host "Restarting in $RestartDelaySec seconds. Press Q to cancel the restart." -ForegroundColor Yellow
    $cancel = $false
    try {
        # Throw away any keys that were pressed earlier.
        while ([Console]::KeyAvailable) { [void][Console]::ReadKey($true) }
    } catch { }
    for ($i = $RestartDelaySec; $i -gt 0; $i--) {
        Write-Host "  $i..." -ForegroundColor Yellow
        for ($tick = 0; $tick -lt 10; $tick++) {
            Start-Sleep -Milliseconds 100
            try {
                if ([Console]::KeyAvailable) {
                    $key = [Console]::ReadKey($true)
                    if ($key.Key -eq [ConsoleKey]::Q) { $cancel = $true; break }
                }
            } catch { }
        }
        if ($cancel) { break }
    }
    if ($cancel) {
        Write-RestartLog 'Restart cancelled by user (Q pressed).'
        break
    }

    # Safety check before restarting: make sure nothing else started a server meanwhile.
    $already = Get-RunningServer
    if ($already.Count -gt 0) {
        Write-RestartLog "Another Hytale server is already running (process id: $(($already | ForEach-Object { $_.ProcessId }) -join ', ')). Not restarting."
        exit 1
    }

    Write-RestartLog 'Restarting server.'
}
