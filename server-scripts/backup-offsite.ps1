<#
    backup-offsite.ps1  -  Copies the Hytale server's world and plugin data
    to a SECOND place (USB drive, second drive, or a cloud-synced folder),
    so a dead disk or a broken PC does not take your world with it.

    Usage (from a PowerShell window):
      .\backup-offsite.ps1                                                 (to C:\SkyIslandsBackups)
      .\backup-offsite.ps1 -Destination '\\OTHER-PC\SkyIslandsBackups'      (later: a shared folder on another PC)
      .\backup-offsite.ps1 -Destination 'D:\SkyIslandsBackups'
      .\backup-offsite.ps1 -Destination "$env:USERPROFILE\OneDrive\SkyIslandsBackups" -Keep 30

    Settings:
      -ServerDir    server folder                     (default C:\HytaleServerTest)
      -Destination  where the zips go                 (default C:\SkyIslandsBackups, on this PC,
                                                       outside the server folder; a shared folder on
                                                       another PC like \\OTHER-PC\SkyIslandsBackups also works)
      -Keep         how many dated zips to keep        (default 14; older ones are deleted)

    What goes into each zip (SkyIslands-yyyy-MM-dd_HHmm.zip):
      - <ServerDir>\universe          (the worlds, islands, players)
      - <ServerDir>\mods              (plugin data/config folders; the .jar files are skipped)
      - permissions.json, config.json, bans.json, whitelist.json from the server folder, if present

    The server can stay running. Some files the server keeps locked may be
    skipped; the summary at the end lists them.

    Exit codes (shown as "Last Run Result" in Task Scheduler):
      0 = backup made, nothing skipped
      2 = backup made, but some locked files were skipped (see summary / backup-log.txt)
      1 = backup failed
      3 = skipped: the destination (second PC / USB drive) could not be reached.
          Nothing was copied; a line is added to offsite-backup-log.txt next to this script.

    =====================================================================
    RUN IT AUTOMATICALLY EVERY 6 HOURS (Windows Task Scheduler)
    =====================================================================
      1. Press Windows+R, type  taskschd.msc  and press Enter.
      2. On the right, click "Create Basic Task...".
      3. Name: SkyIslands Offsite Backup   ->  Next.
      4. Trigger: "Daily"  ->  Next. Pick today, a start time (e.g. 00:00),
         "Recur every 1 days"  ->  Next.
      5. Action: "Start a program"  ->  Next.
           Program/script:   powershell.exe
           Add arguments:    -NoProfile -ExecutionPolicy Bypass -File "C:\HytaleServerTest\server-scripts\backup-offsite.ps1" -Destination "D:\SkyIslandsBackups"
         (Change both paths to where YOU put this script and where the backups should go.)
         ->  Next.
      6. Tick "Open the Properties dialog for this task when I click Finish"  ->  Finish.
      7. In Properties, go to the "Triggers" tab, select the trigger, click "Edit...".
         Tick "Repeat task every:" and type  6 hours  in the box,
         set "for a duration of:" to  Indefinitely.  ->  OK.
      8. (Optional) "Settings" tab: tick "Run task as soon as possible after a
         scheduled start is missed", so a backup still happens if the PC was off.
      9. OK. To test it now: right-click the task -> Run, then check the destination folder.

      Note: a OneDrive / Google Drive folder only uploads while you are logged in
      to Windows, so keep the default "Run only when user is logged on".

    One-line alternative (paste into Command Prompt, cmd.exe, NOT PowerShell;
    change the two paths first):

      schtasks /Create /TN "SkyIslands Offsite Backup" /SC HOURLY /MO 6 /TR "powershell.exe -NoProfile -ExecutionPolicy Bypass -File \"C:\HytaleServerTest\server-scripts\backup-offsite.ps1\" -Destination \"D:\SkyIslandsBackups\""

    To remove it later:  schtasks /Delete /TN "SkyIslands Offsite Backup" /F
    =====================================================================
#>
param(
    [string]$ServerDir = 'C:\HytaleServerTest',
    [string]$Destination = 'C:\SkyIslandsBackups',
    [ValidateRange(1, 10000)]
    [int]$Keep = 14
)

$ErrorActionPreference = 'Stop'
$started = Get-Date

function Say([string]$Text, [string]$Color = 'Gray') { Write-Host $Text -ForegroundColor $Color }

# Writes one line to backup-log.txt in the destination, so you can check
# scheduled runs later. Never stops the backup if it fails.
function Write-BackupLog([string]$Text) {
    try {
        $line = '{0}  {1}' -f (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'), $Text
        Add-Content -Path (Join-Path $Destination 'backup-log.txt') -Value $line -ErrorAction Stop
    } catch { }
}

# --- 1. Check the folders --------------------------------------------------
try {
    $ServerDir = (Resolve-Path -Path $ServerDir -ErrorAction Stop).ProviderPath.TrimEnd('\')
} catch {
    Say "Server folder not found: $ServerDir" Red
    exit 1
}
$universe = Join-Path $ServerDir 'universe'
$mods     = Join-Path $ServerDir 'mods'
if (-not (Test-Path $universe)) {
    Say "No 'universe' folder in $ServerDir - is -ServerDir right?" Red
    exit 1
}

# The destination's drive must exist (for example, the USB drive is plugged in).
$destFull = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Destination).TrimEnd('\')
$destRoot = [System.IO.Path]::GetPathRoot($destFull)
# A log next to this script too, because when the destination is unreachable we can't write there.
function Write-LocalLog([string]$Text) {
    try {
        $line = '{0}  {1}' -f (Get-Date -Format 'yyyy-MM-dd HH:mm:ss'), $Text
        Add-Content -Path (Join-Path $PSScriptRoot 'offsite-backup-log.txt') -Value $line -ErrorAction Stop
    } catch { }
}
if (-not $destRoot -or -not (Test-Path $destRoot)) {
    if ($destFull.StartsWith('\\')) {
        Say "Can't reach the shared folder $destRoot." Yellow
        Say "Is the second PC on and awake, and is the folder still shared? (SERVER-GUIDE: 'Offsite copy to your second PC')" Yellow
        if ($destFull -like '\\OTHER-PC\*') { Say "OTHER-PC is a placeholder: use your second PC's real name." Yellow }
    } else {
        Say "The destination drive $destRoot is not available. Is the USB drive plugged in?" Yellow
    }
    Say "Skipped this backup; nothing was copied. The next scheduled run will try again." Yellow
    Write-LocalLog "SKIPPED: $destRoot not reachable"
    exit 3
}

# Refuse a destination inside the server folder: that is not a second place.
if (($destFull + '\').StartsWith($ServerDir + '\', [System.StringComparison]::OrdinalIgnoreCase)) {
    Say "The destination ($destFull) is inside the server folder. Pick a different place," Red
    Say "for example a USB drive, a second drive, or your OneDrive / Google Drive folder." Red
    exit 1
}

# Warn (but continue) if it is on the same drive as the server.
$serverRoot = [System.IO.Path]::GetPathRoot($ServerDir)
$isCloudFolder = $destFull -match 'OneDrive|Google Drive|GoogleDrive|My Drive|Dropbox'
if (($serverRoot -eq $destRoot) -and -not $isCloudFolder) {
    Say "WARNING: the destination is on the same drive ($destRoot) as the server." Yellow
    Say "         If that disk dies, these backups die with it. A USB drive, a second" Yellow
    Say "         drive or a cloud-synced folder (OneDrive, Google Drive) is safer." Yellow
}

if (-not (Test-Path $destFull)) {
    New-Item -ItemType Directory -Path $destFull -Force | Out-Null
}
$Destination = $destFull

# --- 2. Copy everything to a temporary staging folder ----------------------
# The server keeps world database files open, so zipping them directly can
# fail. robocopy copies what it can and retries locked files once.
$stamp   = Get-Date -Format 'yyyy-MM-dd_HHmm'
$zipName = "SkyIslands-$stamp.zip"
if (Test-Path (Join-Path $Destination $zipName)) {
    $zipName = "SkyIslands-$stamp" + (Get-Date -Format 'ss') + '.zip'
}
$workDir = Join-Path $env:TEMP ("SkyIslandsBackup-" + (Get-Date -Format 'yyyyMMdd_HHmmss'))
$staging = Join-Path $workDir 'data'
$zipTemp = Join-Path $workDir $zipName

$skipped  = New-Object System.Collections.ArrayList
$exitCode = 0

# Runs robocopy and collects the files it finally could not copy.
function Copy-WithRobocopy([string]$From, [string]$To, [string[]]$Extra) {
    $ErrorActionPreference = 'Continue'
    $rcArgs = @($From, $To, '/E', '/R:1', '/W:1', '/NP', '/NFL', '/NDL', '/NJH', '/NJS') + $Extra
    $out = & robocopy.exe @rcArgs
    $code = $LASTEXITCODE
    # robocopy error lines look like:
    #   2026/12/21 10:00:00 ERROR 32 (0x00000020) Copying File C:\...\file
    # It then retries once. Only if it prints "RETRY LIMIT EXCEEDED" was the
    # file really skipped.
    $lastFile = $null
    foreach ($line in $out) {
        $s = "$line"
        if ($s -match 'ERROR \d+ \(0x[0-9A-Fa-f]+\)\s+\S+\s+\S+\s+(.+)$') {
            $lastFile = $Matches[1].Trim()
        } elseif ($s -match 'RETRY LIMIT EXCEEDED' -and $lastFile) {
            if (-not ($skipped -contains $lastFile)) { [void]$skipped.Add($lastFile) }
            $lastFile = $null
        }
    }
    # robocopy codes 0-7 = OK; 8-15 = some files failed; 16 = fatal error.
    return $code
}

try {
    New-Item -ItemType Directory -Path $staging -Force | Out-Null
    Say "Copying world data from $ServerDir ..." Cyan

    $before = $skipped.Count
    $rc1 = Copy-WithRobocopy $universe (Join-Path $staging 'universe') @()
    if ($rc1 -ge 16) { throw "robocopy could not copy the universe folder (code $rc1)." }
    if ($rc1 -ge 8 -and $skipped.Count -eq $before) {
        [void]$skipped.Add("$universe (some files, robocopy code $rc1)")
    }

    if (Test-Path $mods) {
        # /XF *.jar = skip the plugin jar files themselves (you can re-download/rebuild them).
        $before = $skipped.Count
        $rc2 = Copy-WithRobocopy $mods (Join-Path $staging 'mods') @('/XF', '*.jar')
        if ($rc2 -ge 16) { throw "robocopy could not copy the mods folder (code $rc2)." }
        if ($rc2 -ge 8 -and $skipped.Count -eq $before) {
            [void]$skipped.Add("$mods (some files, robocopy code $rc2)")
        }
    } else {
        Say "No 'mods' folder found; skipping it." Yellow
    }

    foreach ($f in 'permissions.json', 'config.json', 'bans.json', 'whitelist.json') {
        $src = Join-Path $ServerDir $f
        if (Test-Path $src) {
            try { Copy-Item -Path $src -Destination $staging -Force }
            catch { [void]$skipped.Add($src) }
        }
    }

    # --- 3. Zip the staging copy -------------------------------------------
    Say "Making $zipName ..." Cyan
    # .NET's zip writer is used because it is faster than Compress-Archive
    # and handles files over 2 GB.
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    [System.IO.Compression.ZipFile]::CreateFromDirectory(
        $staging, $zipTemp, [System.IO.Compression.CompressionLevel]::Optimal, $false)

    # --- 4. Move the finished zip to the destination ------------------------
    # (Moving a finished file means a cloud folder never uploads a half-made zip.)
    Say "Moving it to $Destination ..." Cyan
    $finalZip = Join-Path $Destination $zipName
    Move-Item -Path $zipTemp -Destination $finalZip -Force
}
catch {
    Say ''
    Say "BACKUP FAILED: $($_.Exception.Message)" Red
    Write-BackupLog "FAILED: $($_.Exception.Message)"
    $exitCode = 1
}
finally {
    # --- 5. Delete the staging folder ---------------------------------------
    if (Test-Path $workDir) {
        Remove-Item -Path $workDir -Recurse -Force -ErrorAction SilentlyContinue
    }
}
if ($exitCode -eq 1) { exit 1 }

# --- 6. Delete the oldest zips beyond -Keep ---------------------------------
# File names start with the date, so sorting by name sorts oldest to newest.
$all = @(Get-ChildItem -Path $Destination -Filter 'SkyIslands-*.zip' -File | Sort-Object Name -Descending)
$removed = 0
if ($all.Count -gt $Keep) {
    foreach ($old in $all[$Keep..($all.Count - 1)]) {
        try { Remove-Item -Path $old.FullName -Force; $removed++ }
        catch { Say "Could not delete old backup $($old.Name): $($_.Exception.Message)" Yellow }
    }
}
$keptCount = [Math]::Min($all.Count, $Keep)

# --- 7. Summary -------------------------------------------------------------
$sizeMB  = [Math]::Round((Get-Item $finalZip).Length / 1MB, 1)
$seconds = [Math]::Round(((Get-Date) - $started).TotalSeconds)

Say ''
Say '==================== Backup summary ====================' Green
Say "  Backup file : $finalZip" Green
Say "  Size        : $sizeMB MB" Green
Say "  Took        : $seconds seconds" Green
Say "  Backups kept: $keptCount (deleted $removed older)" Green
if ($skipped.Count -gt 0) {
    Say "  Skipped     : $($skipped.Count) file(s) the server had locked:" Yellow
    $skipped | Select-Object -First 20 | ForEach-Object { Say "      $_" Yellow }
    if ($skipped.Count -gt 20) { Say "      ... and $($skipped.Count - 20) more" Yellow }
    Say '  Usually harmless (lock/temp files). If world files are often skipped,' Yellow
    Say '  run the backup right after typing "stop" in the server window.' Yellow
    $exitCode = 2
} else {
    Say '  Skipped     : none' Green
}
Say '========================================================' Green

Write-LocalLog ("OK: {0} to {1}" -f $zipName, $Destination)
Write-BackupLog ("OK: {0} ({1} MB), skipped {2} file(s), kept {3}, deleted {4}" -f $zipName, $sizeMB, $skipped.Count, $keptCount, $removed)
exit $exitCode
