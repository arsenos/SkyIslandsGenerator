<#
    setup-frequent-backup.ps1  -  Registers the 15-minute quick backup in Task Scheduler.

    Easiest: double-click setup-frequent-backup.bat.

    Settings (all optional):
      -ServerDir      server folder                      (default C:\HytaleServerTest)
      -Destination    where the slot folders go          (default C:\HytaleServerTest-QuickBackups)
      -Slots          how many copies to keep            (default 48 = last 12 hours)
      -EveryMinutes   minutes between runs               (default 15)
      -GapMs          throttle, see backup-frequent.ps1  (default 2)
      -Check          only show the job's last result and next run
      -Remove         delete the job (the slot folders are not touched)

    Run it again to change a setting: it replaces the old job.
#>
param(
    [string]$ServerDir = 'C:\HytaleServerTest',
    [string]$Destination,
    [ValidateRange(2, 200)]
    [int]$Slots = 48,
    [ValidateRange(5, 120)]
    [int]$EveryMinutes = 15,
    [ValidateRange(0, 1000)]
    [int]$GapMs = 2,
    [switch]$Check,
    [switch]$Remove
)

$ErrorActionPreference = 'Stop'
$TaskName = 'SkyIslands Quick Backup'
function Say([string]$Text, [string]$Color = 'Gray') { Write-Host $Text -ForegroundColor $Color }

function Show-Status {
    $ErrorActionPreference = 'Continue'
    $null = & schtasks.exe /Query /TN $TaskName 2>$null
    if ($LASTEXITCODE -ne 0) { Say "There is no `"$TaskName`" job." Yellow; return }
    try {
        $info = Get-ScheduledTaskInfo -TaskName $TaskName -ErrorAction Stop
        $res = switch ($info.LastTaskResult) {
            0 { 'OK' } 2 { 'OK, a few locked files skipped' } 1 { 'FAILED: see quick-backup-log.txt' }
            267009 { 'Still running' } 267011 { 'Has not run yet' } default { "Code $($info.LastTaskResult)" }
        }
        Say "Job        : $TaskName" Green
        Say "Last run   : $($info.LastRunTime)"
        Say "Last result: $res"
        Say "Next run   : $($info.NextRunTime)"
    } catch {
        & schtasks.exe /Query /TN $TaskName /V /FO LIST
    }
}

if ($Check) { Show-Status; exit 0 }
if ($Remove) {
    & schtasks.exe /Delete /TN $TaskName /F
    if ($LASTEXITCODE -eq 0) { Say "Removed `"$TaskName`". The slot folders were not touched." Green; exit 0 }
    Say 'Could not remove the job (maybe it does not exist).' Yellow
    exit 1
}

$script = Join-Path $PSScriptRoot 'backup-frequent.ps1'
if (-not (Test-Path $script)) { Say "backup-frequent.ps1 is not next to this script." Red; exit 1 }
$script = (Resolve-Path $script).ProviderPath
try {
    $ServerDir = (Resolve-Path -Path $ServerDir -ErrorAction Stop).ProviderPath.TrimEnd('\')
} catch {
    Say "Server folder not found: $ServerDir  (use -ServerDir)" Red
    exit 1
}
if ([string]::IsNullOrWhiteSpace($Destination)) { $Destination = $ServerDir + '-QuickBackups' }
$Destination = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Destination).TrimEnd('\')

function Esc([string]$s) { return [System.Security.SecurityElement]::Escape($s) }
$arguments = '-NoProfile -ExecutionPolicy Bypass -WindowStyle Hidden -File "{0}" -ServerDir "{1}" -Destination "{2}" -Slots {3} -GapMs {4}' -f `
    $script, $ServerDir, $Destination, $Slots, $GapMs
$start = (Get-Date).AddMinutes(2).ToString('yyyy-MM-ddTHH:mm:00')
$user = if ($env:USERDOMAIN) { "$env:USERDOMAIN\$env:USERNAME" } else { $env:USERNAME }

$xml = @"
<?xml version="1.0" encoding="UTF-16"?>
<Task version="1.2" xmlns="http://schemas.microsoft.com/windows/2004/02/mit/task">
  <RegistrationInfo>
    <Description>Sky Islands: gentle incremental world copy every $EveryMinutes minutes into $(Esc $Destination) (backup-frequent.ps1).</Description>
  </RegistrationInfo>
  <Triggers>
    <TimeTrigger>
      <Repetition>
        <Interval>PT$($EveryMinutes)M</Interval>
        <StopAtDurationEnd>false</StopAtDurationEnd>
      </Repetition>
      <StartBoundary>$start</StartBoundary>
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
    <StartWhenAvailable>false</StartWhenAvailable>
    <ExecutionTimeLimit>PT1H</ExecutionTimeLimit>
    <Priority>9</Priority>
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

$xmlFile = Join-Path $env:TEMP 'SkyIslandsQuickBackupTask.xml'
[System.IO.File]::WriteAllText($xmlFile, $xml, [System.Text.Encoding]::Unicode)
Say "Registering `"$TaskName`" (every $EveryMinutes minutes, keeps $Slots copies)..." Cyan
& schtasks.exe /Create /TN $TaskName /XML $xmlFile /F
$ok = $LASTEXITCODE
Remove-Item $xmlFile -Force -ErrorAction SilentlyContinue
if ($ok -ne 0) { Say 'Task Scheduler refused the job. Nothing else was changed.' Red; exit 1 }
Say "Done. Quick backups go to $Destination (first one in about 2 minutes)." Green
Say "Check later with:  setup-frequent-backup.bat -Check   (log: quick-backup-log.txt in that folder)"
exit 0
