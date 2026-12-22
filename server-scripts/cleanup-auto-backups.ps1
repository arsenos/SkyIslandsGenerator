<#
    cleanup-auto-backups.ps1  -  Keeps the server's own hourly backups from filling the disk.

    The server's built-in backup writes a zip every hour into C:\HytaleBackups\auto and never deletes
    any. This keeps (Sam's choice, batch 13):
      - every backup from the last 24 hours,
      - plus the newest backup of each day for the 7 days before that,
    and deletes the other .zip files in that folder (only .zip files, only in that one folder, never in
    sub-folders). About 30 zips at most.

    backup-frequent.ps1 runs this at the end of every quick backup (every 15 minutes), so nothing else
    needs setting up. You can also run it by hand:
      .\cleanup-auto-backups.ps1                     (deletes)
      .\cleanup-auto-backups.ps1 -WhatIf             (only lists what it would delete)
      .\cleanup-auto-backups.ps1 -Folder 'D:\Backups\auto' -KeepHours 24 -KeepDays 7
#>
param(
    [string]$Folder = 'C:\HytaleBackups\auto',
    [ValidateRange(1, 720)]
    [int]$KeepHours = 24,
    [ValidateRange(0, 365)]
    [int]$KeepDays = 7,
    [switch]$WhatIf
)

if (-not (Test-Path -LiteralPath $Folder -PathType Container)) { exit 0 }
$now = Get-Date
$zips = @(Get-ChildItem -LiteralPath $Folder -File -Filter '*.zip' | Sort-Object LastWriteTime -Descending)
if ($zips.Count -eq 0) { exit 0 }

$keep = @{}
$recentCut = $now.AddHours(-$KeepHours)
$oldCut = $now.AddHours(-$KeepHours).AddDays(-$KeepDays)
$daysSeen = @{}
foreach ($z in $zips) {
    if ($z.LastWriteTime -ge $recentCut) { $keep[$z.FullName] = $true; continue }
    if ($z.LastWriteTime -lt $oldCut) { continue }
    $day = $z.LastWriteTime.ToString('yyyy-MM-dd')
    if (-not $daysSeen.ContainsKey($day)) {   # the list is newest first, so this is the day's newest
        $daysSeen[$day] = $true
        $keep[$z.FullName] = $true
    }
}
# never delete the newest backup, whatever its age
$keep[$zips[0].FullName] = $true

$deleted = 0
foreach ($z in $zips) {
    if ($keep.ContainsKey($z.FullName)) { continue }
    if ($WhatIf) { Write-Host "Would delete $($z.Name)"; continue }
    try {
        Remove-Item -LiteralPath $z.FullName -Force -ErrorAction Stop
        $deleted++
    } catch {
        Write-Host "Could not delete $($z.Name): $($_.Exception.Message)"
    }
}
if (-not $WhatIf -and $deleted -gt 0) {
    Write-Host "Removed $deleted old hourly backup(s) from $Folder; kept $($keep.Count)."
}
exit 0
