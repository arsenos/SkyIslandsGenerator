<#
    backup-frequent.ps1  -  Quick, gentle backup of the world every 15 minutes.

    Sits between the server's own hourly backups and the 6-hour offsite copy:
    if someone griefs an island or a world file breaks, you lose at most 15 minutes.

    How it stays gentle (no lag spike in game):
      - runs at the lowest CPU and disk priority Windows has ("Idle"),
      - robocopy copies ONE file at a time and waits a little between blocks (-GapMs),
      - it only copies files that changed (incremental): the backup is a set of
        rotating "slot" folders, and each run refreshes the oldest slot, so robocopy
        skips everything that hasn't changed since that slot was last written.

    Usage (from a PowerShell window):
      .\backup-frequent.ps1
      .\backup-frequent.ps1 -Destination 'D:\SkyIslandsQuick' -Slots 16

    Settings:
      -ServerDir    server folder                         (default C:\HytaleServerTest)
      -Destination  where the slot folders go             (default C:\HytaleServerTest-QuickBackups,
                                                            next to the server folder, not inside it)
      -Slots        how many 15-minute copies to keep     (default 48 = the last 12 hours)
      -GapMs        pause between 64 KB blocks, in ms     (default 2; 0 = full speed, bigger = gentler)

    Each slot folder (slot-01 ... slot-48) holds universe\ and mods\ (no .jar files) and a
    taken-at.txt with the time it was made. To find the newest: look at taken-at.txt, or sort the
    slot folders by "Date modified".

    TO RESTORE: stop the server, rename C:\HytaleServerTest\universe to universe-broken, copy the
    universe folder from the slot you want back into C:\HytaleServerTest, start the server.

    Quick copies are taken while the server runs, so a file it was writing at that moment can be
    a little out of step. The server's own hourly backup is the clean one; this is the "lose at
    most 15 minutes" safety net.

    Exit codes: 0 = done, 2 = done but some locked files were skipped, 1 = failed.

    Set it up to run every 15 minutes: double-click setup-frequent-backup.bat.
#>
param(
    [string]$ServerDir = 'C:\HytaleServerTest',
    [string]$Destination,
    [ValidateRange(2, 200)]
    [int]$Slots = 48,
    [ValidateRange(0, 1000)]
    [int]$GapMs = 2
)

$ErrorActionPreference = 'Stop'
$started = Get-Date

function Say([string]$Text, [string]$Color = 'Gray') { Write-Host $Text -ForegroundColor $Color }

# Lowest priority for this PowerShell and every robocopy it starts.
try { (Get-Process -Id $PID).PriorityClass = 'Idle' } catch { }

try {
    $ServerDir = (Resolve-Path -Path $ServerDir -ErrorAction Stop).ProviderPath.TrimEnd('\')
} catch {
    Say "Server folder not found: $ServerDir" Red
    exit 1
}
if ([string]::IsNullOrWhiteSpace($Destination)) { $Destination = $ServerDir + '-QuickBackups' }
$Destination = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Destination).TrimEnd('\')
if (($Destination + '\').StartsWith($ServerDir + '\', [System.StringComparison]::OrdinalIgnoreCase)) {
    Say "The destination is inside the server folder. Pick a folder next to it instead." Red
    exit 1
}
$universe = Join-Path $ServerDir 'universe'
$mods     = Join-Path $ServerDir 'mods'
if (-not (Test-Path $universe)) {
    Say "No 'universe' folder in $ServerDir - is -ServerDir right?" Red
    exit 1
}
New-Item -ItemType Directory -Path $Destination -Force | Out-Null
$logFile = Join-Path $Destination 'quick-backup-log.txt'
function Write-Log([string]$Text) {
    try { Add-Content -Path $logFile -Value ('{0}  {1}' -f (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'), $Text) } catch { }
}

# Only one run at a time: if the last one is still going (a slow disk), skip this one.
$lockFile = Join-Path $Destination 'running.lock'
try {
    $lock = [System.IO.File]::Open($lockFile, 'OpenOrCreate', 'ReadWrite', 'None')
} catch {
    Say 'The previous quick backup is still running; skipping this one.' Yellow
    Write-Log 'SKIPPED: previous run still going'
    exit 0
}

$exitCode = 0
try {
    # Pick the slot: the one with the oldest taken-at time (an empty slot first).
    $target = $null
    $oldest = [DateTime]::MaxValue
    for ($i = 1; $i -le $Slots; $i++) {
        $dir = Join-Path $Destination ('slot-{0:D2}' -f $i)
        $stampFile = Join-Path $dir 'taken-at.txt'
        if (-not (Test-Path $stampFile)) { $target = $dir; break }
        $t = (Get-Item $stampFile).LastWriteTime
        if ($t -lt $oldest) { $oldest = $t; $target = $dir }
    }
    Say "Quick backup into $target ..." Cyan

    # Mark the slot as "being written" first, so a half-made slot never looks like the newest.
    New-Item -ItemType Directory -Path $target -Force | Out-Null
    $stampFile = Join-Path $target 'taken-at.txt'
    Set-Content -Path $stampFile -Value 'INCOMPLETE - a backup was being written here'
    (Get-Item $stampFile).LastWriteTime = [DateTime]'2000-01-01'

    $gap = @()
    if ($GapMs -gt 0) { $gap = @("/IPG:$GapMs") }
    $common = @('/MIR', '/R:1', '/W:1', '/NP', '/NFL', '/NDL', '/NJH', '/NJS', '/XJ') + $gap
    $worst = 0
    $ErrorActionPreference = 'Continue'
    & robocopy.exe $universe (Join-Path $target 'universe') @common | Out-Null
    $worst = [Math]::Max($worst, $LASTEXITCODE)
    if (Test-Path $mods) {
        & robocopy.exe $mods (Join-Path $target 'mods') @common '/XF' '*.jar' | Out-Null
        $worst = [Math]::Max($worst, $LASTEXITCODE)
    }
    $ErrorActionPreference = 'Stop'
    if ($worst -ge 16) { throw "robocopy failed (code $worst)." }

    Set-Content -Path $stampFile -Value ("Taken at {0}" -f (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'))
    if ($worst -ge 8) { $exitCode = 2 }

    # Slots beyond -Slots (if you lowered it) are removed.
    Get-ChildItem -Path $Destination -Directory -Filter 'slot-*' | ForEach-Object {
        $n = 0
        if ([int]::TryParse($_.Name.Substring(5), [ref]$n) -and $n -gt $Slots) {
            Remove-Item -Path $_.FullName -Recurse -Force -ErrorAction SilentlyContinue
        }
    }

    # Batch 13: tidy the server's own hourly backups too (last 24 h + one a day for 7 days).
    $cleanup = Join-Path $PSScriptRoot 'cleanup-auto-backups.ps1'
    if (Test-Path -LiteralPath $cleanup) {
        try {
            $out = & $cleanup 2>&1 | Out-String
            if ($out.Trim()) { Write-Log ("Hourly backups: {0}" -f $out.Trim()) }
        } catch {
            Write-Log "Hourly backup cleanup failed: $($_.Exception.Message)"
        }
    }

    $secs = [Math]::Round(((Get-Date) - $started).TotalSeconds)
    $note = if ($exitCode -eq 2) { ', some locked files skipped' } else { '' }
    Say "Done in $secs s$note." Green
    Write-Log ("OK: {0} in {1} s{2}" -f (Split-Path $target -Leaf), $secs, $note)
}
catch {
    Say "QUICK BACKUP FAILED: $($_.Exception.Message)" Red
    Write-Log "FAILED: $($_.Exception.Message)"
    $exitCode = 1
}
finally {
    $lock.Close()
    Remove-Item $lockFile -Force -ErrorAction SilentlyContinue
}
exit $exitCode
