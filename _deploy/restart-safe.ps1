# Safe deploy/restart for the Hytale test server. Never leaves two servers running.
# Usage: restart-safe.ps1 [-Jar <path to new plugin jar>]
param([string]$Jar = "")
$ErrorActionPreference = 'Stop'
$root = 'C:\HytaleServerTest'
$type = 'C:\Users\arsen\AppData\Local\Temp\claude\s\785813733940\scratchpad\typestop.ps1'
function Get-ServerJava { @(Get-CimInstance Win32_Process -Filter "Name='java.exe'" | Where-Object { $_.CommandLine -match 'HytaleServer\.jar' }) }
function Send-Console($procId, $text) {
    $p = Start-Process powershell -ArgumentList '-NoProfile','-ExecutionPolicy','Bypass','-File',$type,'-TargetPid',"$procId",'-Text',$text -WindowStyle Hidden -Wait -PassThru
    return $p.ExitCode
}

# 1. stop every running server: Enter (flush half-typed input), then "stop", then wait up to 90 s
foreach ($j in Get-ServerJava) {
    $procId = $j.ProcessId
    Send-Console $procId '""' | Out-Null
    Start-Sleep -Milliseconds 500
    $rc = Send-Console $procId 'stop'
    Write-Output "sent stop to $procId (rc $rc)"
    $deadline = (Get-Date).AddSeconds(90)
    while ((Get-Process -Id $procId -ErrorAction SilentlyContinue) -and (Get-Date) -lt $deadline) { Start-Sleep -Milliseconds 500 }
    if (Get-Process -Id $procId -ErrorAction SilentlyContinue) {
        Write-Output "server $procId ignored stop for 90 s: force-killing"
        Stop-Process -Id $procId -Force
        Start-Sleep 2
    }
}
Get-CimInstance Win32_Process -Filter "Name='cmd.exe'" | Where-Object { $_.CommandLine -match 'HytaleServer\.jar' } |
    ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
if ((Get-ServerJava).Count -gt 0) { throw "A HytaleServer java process is still alive; not starting another." }

# 2. world database locks must be free
foreach ($lock in Get-ChildItem "$root\universe\worlds\*\db\LOCK" -ErrorAction SilentlyContinue) {
    try { $fs = [IO.File]::Open($lock.FullName, 'Open', 'ReadWrite', 'None'); $fs.Close() }
    catch { throw "World lock still held: $($lock.FullName)" }
}

# 3. optional jar swap (old jar backed up first)
if ($Jar) {
    $bk = "$root\mods-backup-" + (Get-Date -Format 'yyyy-MM-dd_HHmmss')
    New-Item -ItemType Directory $bk -Force | Out-Null
    Copy-Item "$root\mods\SkyIslandsGenerator-0.1.0.jar" $bk
    Copy-Item "$root\mods\com.skyislands_SkyIslandsGenerator\config.json" $bk -ErrorAction SilentlyContinue
    Copy-Item $Jar "$root\mods\SkyIslandsGenerator-0.1.0.jar" -Force
    Write-Output "backup $bk"
}

# 4. start exactly once, wait for "Universe ready!"
Start-Process cmd.exe -WorkingDirectory $root -ArgumentList '/k','title Hytale Server && "C:\Users\arsen\AppData\Local\Programs\IntelliJ IDEA\jbr\bin\java.exe" -jar HytaleServer.jar --assets Assets.zip'
$t0 = Get-Date
do {
    Start-Sleep 3
    $log = (Get-ChildItem "$root\logs" -File -Filter '*server.log' | Sort-Object LastWriteTime | Select-Object -Last 1).FullName
    $ready = Select-String -Path $log -Pattern 'Universe ready!' -Quiet
} until ($ready -or ((Get-Date) - $t0).TotalSeconds -gt 120)
$bad = @(Select-String -Path $log -Pattern 'SEVERE|Exception' | Where-Object { $_.Line -notmatch 'Reallocate' })
Write-Output ("ready=$ready errors=$($bad.Count) servers=$((Get-ServerJava).Count) log=$log")
$bad | Select-Object -First 5 | ForEach-Object { $_.Line }
