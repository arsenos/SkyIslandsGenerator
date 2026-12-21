<#
    setup-offsite-backup.ps1  -  Sets up the automatic offsite backup for you.

    It registers a Windows Task Scheduler job called "SkyIslands Offsite Backup"
    that runs backup-offsite.ps1 (in this same folder) every 6 hours, runs it
    once right away to test it, and tells you how it went.

    Easiest: double-click setup-offsite-backup.bat and answer the question.

    Or from a PowerShell window:
      .\setup-offsite-backup.ps1 -Destination 'D:\SkyIslandsBackups'
      .\setup-offsite-backup.ps1 -Destination "$env:USERPROFILE\OneDrive\SkyIslandsBackups" -Keep 30

    Settings:
      -Destination  where the backup zips go (asked for if you leave it out)
      -ServerDir    server folder                      (default C:\HytaleServerTest)
      -Keep         how many dated zips to keep         (default 14)
      -EveryHours   hours between backups               (default 6)
      -SkipTest     register the job but don't run it now
      -Check        only show the job's last result and next run
      -Remove       delete the job (your backup zips are not touched)

    Run it again any time to change the destination: it replaces the old job.
#>
param(
    [string]$Destination,
    [string]$ServerDir = 'C:\HytaleServerTest',
    [ValidateRange(1, 10000)]
    [int]$Keep = 14,
    [ValidateRange(1, 24)]
    [int]$EveryHours = 6,
    [switch]$SkipTest,
    [switch]$Check,
    [switch]$Remove
)

$ErrorActionPreference = 'Stop'
$TaskName = 'SkyIslands Offsite Backup'

function Say([string]$Text, [string]$Color = 'Gray') { Write-Host $Text -ForegroundColor $Color }

function Show-HowTo {
    Say ''
    Say 'How to check it later:' Cyan
    Say "  setup-offsite-backup.bat -Check"
    Say "  (or: schtasks /Query /TN `"$TaskName`" /V /FO LIST)"
    Say '  Each run also adds a line to backup-log.txt in the destination folder.'
    Say 'How to remove it:' Cyan
    Say "  setup-offsite-backup.bat -Remove"
    Say "  (or: schtasks /Delete /TN `"$TaskName`" /F)"
}

# What backup-offsite.ps1's exit code means.
function Describe-Result([long]$Code) {
    switch ($Code) {
        0          { return 'OK: backup made, nothing skipped.' }
        2          { return 'OK: backup made, a few locked files were skipped (usually harmless).' }
        1          { return 'FAILED: see backup-log.txt in the destination folder.' }
        3          { return 'SKIPPED: the second PC / drive could not be reached (see offsite-backup-log.txt next to the script).' }
        267009     { return 'Still running.' }
        267011     { return 'Has not run yet.' }
        default    { return "Unexpected result code $Code. Run backup-offsite.ps1 by hand to see the error." }
    }
}

# Shows the job's state, last result and next run. Returns $false if there is no job.
function Show-Status {
    $ErrorActionPreference = 'Continue'   # schtasks writes to stderr when there is no job
    $null = & schtasks.exe /Query /TN $TaskName 2>$null
    if ($LASTEXITCODE -ne 0) {
        Say "There is no `"$TaskName`" job." Yellow
        return $false
    }
    try {
        $task = Get-ScheduledTask -TaskName $TaskName -ErrorAction Stop
        $info = Get-ScheduledTaskInfo -TaskName $TaskName -ErrorAction Stop
        Say "Job        : $TaskName ($($task.State))" Green
        $last = if ($info.LastRunTime -and $info.LastRunTime.Year -gt 2000) { $info.LastRunTime } else { 'never' }
        Say "Last run   : $last"
        Say "Last result: $(Describe-Result $info.LastTaskResult)"
        Say "Next run   : $($info.NextRunTime)"
        $action = $task.Actions | Select-Object -First 1
        if ($action) { Say "Runs       : $($action.Execute) $($action.Arguments)" }
    } catch {
        # Older Windows without the ScheduledTasks module: show schtasks' own report.
        & schtasks.exe /Query /TN $TaskName /V /FO LIST
    }
    return $true
}

# --- -Check / -Remove --------------------------------------------------------
if ($Check) {
    [void](Show-Status)
    Show-HowTo
    exit 0
}
if ($Remove) {
    & schtasks.exe /Delete /TN $TaskName /F
    if ($LASTEXITCODE -eq 0) {
        Say "Removed the `"$TaskName`" job. Your backup zips were not touched." Green
        exit 0
    }
    Say "Could not remove the job (maybe it doesn't exist)." Yellow
    exit 1
}

# --- 1. Find the backup script and the server ---------------------------------
$backupScript = Join-Path $PSScriptRoot 'backup-offsite.ps1'
if (-not (Test-Path $backupScript)) {
    Say "backup-offsite.ps1 is not next to this script ($PSScriptRoot)." Red
    Say 'Keep both files in the same server-scripts folder.' Red
    exit 1
}
$backupScript = (Resolve-Path $backupScript).ProviderPath
try {
    $ServerDir = (Resolve-Path -Path $ServerDir -ErrorAction Stop).ProviderPath.TrimEnd('\')
} catch {
    Say "Server folder not found: $ServerDir  (use -ServerDir to point at it)" Red
    exit 1
}
if (-not (Test-Path (Join-Path $ServerDir 'universe'))) {
    Say "No 'universe' folder in $ServerDir - is -ServerDir right?" Red
    exit 1
}

# --- 2. Ask for the destination if it wasn't given ----------------------------
if ([string]::IsNullOrWhiteSpace($Destination)) {
    Say 'Where should the backups go? Anywhere outside the server folder:' Cyan
    $suggest = 'C:\SkyIslandsBackups'
    Say '  - a folder on this PC outside the server folder, for example C:\SkyIslandsBackups, or'
    Say '  - a shared folder on another PC, for example \\OTHER-PC\SkyIslandsBackups, or'
    Say '  - a cloud-synced folder (OneDrive, Google Drive), or'
    Say '  - a USB drive or second drive, for example D:\SkyIslandsBackups'
    if ($suggest) { Say "  Press Enter to use: $suggest" }
    $answer = Read-Host 'Backup folder'
    if ([string]::IsNullOrWhiteSpace($answer)) { $answer = $suggest }
    if ([string]::IsNullOrWhiteSpace($answer)) {
        Say 'No folder given. Nothing was changed.' Yellow
        exit 1
    }
    $Destination = $answer.Trim().Trim('"')
}

$destFull = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Destination).TrimEnd('\')
$destRoot = [System.IO.Path]::GetPathRoot($destFull)
if (-not $destRoot -or -not (Test-Path $destRoot)) {
    if ($destFull.StartsWith('\\')) {
        Say "Can't reach $destRoot from this PC." Red
        Say "On the second PC: share the folder (SERVER-GUIDE 'Offsite copy to your second PC')," Red
        Say "then test it here: press Windows+R, paste $destRoot and press Enter. A folder should open." Red
    } else {
        Say "The drive for $destFull is not available. Plug in the USB drive or pick another folder." Red
    }
    Say 'Nothing was changed.' Red
    exit 1
}
if (($destFull + '\').StartsWith($ServerDir + '\', [System.StringComparison]::OrdinalIgnoreCase)) {
    Say "The destination is inside the server folder. Pick a different place." Red
    exit 1
}
if (-not (Test-Path $destFull)) {
    New-Item -ItemType Directory -Path $destFull -Force | Out-Null
}

# --- 3. Register the job (as an XML definition: no quoting or length limits) ---
function Esc([string]$s) { return [System.Security.SecurityElement]::Escape($s) }

$arguments = '-NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File "{0}" -Destination "{1}" -ServerDir "{2}" -Keep {3}' -f `
    $backupScript, $destFull, $ServerDir, $Keep
$start = (Get-Date).Date.AddHours((Get-Date).Hour + 1)   # next whole hour
$startText = $start.ToString('yyyy-MM-ddTHH:mm:ss')
$user = if ($env:USERDOMAIN) { "$env:USERDOMAIN\$env:USERNAME" } else { $env:USERNAME }

$xml = @"
<?xml version="1.0" encoding="UTF-16"?>
<Task version="1.2" xmlns="http://schemas.microsoft.com/windows/2004/02/mit/task">
  <RegistrationInfo>
    <Description>Sky Islands: zips the Hytale world and plugin data to $(Esc $destFull) every $EveryHours hours (backup-offsite.ps1).</Description>
  </RegistrationInfo>
  <Triggers>
    <TimeTrigger>
      <Repetition>
        <Interval>PT$($EveryHours)H</Interval>
        <StopAtDurationEnd>false</StopAtDurationEnd>
      </Repetition>
      <StartBoundary>$startText</StartBoundary>
      <Enabled>true</Enabled>
    </TimeTrigger>
  </Triggers>
  <Principals>
    <Principal id="Author">
      <UserId>$(Esc $user)</UserId>
      <LogonType>InteractiveToken</LogonType>
      <RunLevel>LeastPrivilege</RunLevel>
    </Principal>
  </Principals>
  <Settings>
    <MultipleInstancesPolicy>IgnoreNew</MultipleInstancesPolicy>
    <DisallowStartIfOnBatteries>false</DisallowStartIfOnBatteries>
    <StopIfGoingOnBatteries>false</StopIfGoingOnBatteries>
    <StartWhenAvailable>true</StartWhenAvailable>
    <ExecutionTimeLimit>PT3H</ExecutionTimeLimit>
    <Enabled>true</Enabled>
  </Settings>
  <Actions Context="Author">
    <Exec>
      <Command>powershell.exe</Command>
      <Arguments>$(Esc $arguments)</Arguments>
    </Exec>
  </Actions>
</Task>
"@

$xmlFile = Join-Path $env:TEMP 'SkyIslandsOffsiteBackupTask.xml'
[System.IO.File]::WriteAllText($xmlFile, $xml, [System.Text.Encoding]::Unicode)
Say "Registering `"$TaskName`" (every $EveryHours hours, first at $($start.ToString('HH:mm')))..." Cyan
& schtasks.exe /Create /TN $TaskName /XML $xmlFile /F
$created = $LASTEXITCODE
Remove-Item $xmlFile -Force -ErrorAction SilentlyContinue
if ($created -ne 0) {
    Say 'Task Scheduler refused the job (see the message above). Nothing else was changed.' Red
    exit 1
}
Say "Job registered. Backups go to $destFull" Green
Say 'Note: it runs while you are logged in to Windows (needed for OneDrive / Google Drive to upload).'

# --- 4. Run it once now to test -----------------------------------------------
if ($SkipTest) {
    Say 'Skipped the test run (-SkipTest).' Yellow
    [void](Show-Status)
    Show-HowTo
    exit 0
}
Say ''
Say 'Running the job once now to test it. This can take a few minutes; you can close' Cyan
Say 'this window any time, the backup keeps going.' Cyan
& schtasks.exe /Run /TN $TaskName | Out-Null
$deadline = (Get-Date).AddMinutes(60)
$haveModule = $true
Start-Sleep -Seconds 3
while ((Get-Date) -lt $deadline) {
    try {
        $state = (Get-ScheduledTask -TaskName $TaskName -ErrorAction Stop).State
    } catch {
        $haveModule = $false
        break
    }
    if ("$state" -ne 'Running') { break }
    Write-Host '.' -NoNewline
    Start-Sleep -Seconds 5
}
Write-Host ''
if (-not $haveModule) {
    Say 'Started. Check the result in a few minutes with:  setup-offsite-backup.bat -Check' Yellow
} else {
    [void](Show-Status)
    $logFile = Join-Path $destFull 'backup-log.txt'
    if (Test-Path $logFile) {
        Say 'Last line of backup-log.txt:' Cyan
        Get-Content $logFile -Tail 1 | ForEach-Object { Say "  $_" }
    }
}
Show-HowTo
exit 0
