<#
Installs the server on Windows. It starts with the PC, before anybody signs in, without a window.

    powershell -ExecutionPolicy Bypass -File install.ps1 .\relay-windows-amd64.exe

Run it as administrator. Run it again with a newer file to update; -Remove takes it away but keeps the data.
#>
param([string]$File, [switch]$Remove)
$ErrorActionPreference = 'Stop'
$me = [Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()
if (-not $me.IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)) { throw 'Please run this as administrator.' }
$folder = Join-Path $env:ProgramFiles 'Relay'
$data = Join-Path $env:ProgramData 'Relay'
$exe = Join-Path $folder 'relay.exe'
$task = 'Private messenger relay'

function Stop-Relay {
    if (Get-ScheduledTask -TaskName $task -ErrorAction SilentlyContinue) { Stop-ScheduledTask -TaskName $task }
    Get-Process relay -ErrorAction SilentlyContinue | Where-Object Path -eq $exe | Stop-Process -Force
}

if ($Remove) {
    Stop-Relay
    Unregister-ScheduledTask -TaskName $task -Confirm:$false -ErrorAction SilentlyContinue
    Remove-NetFirewallRule -Group $task -ErrorAction SilentlyContinue
    if (Test-Path $exe) { Start-Sleep 1; Remove-Item $exe }
    "Removed. The data is still in $data."
    return
}
if (-not $File -or -not (Test-Path $File)) { throw 'Which file? For example: install.ps1 .\relay-windows-amd64.exe' }

if ((Test-Path $exe) -and (Test-Path $data)) { & $exe backup -data $data } # before every update
Stop-Relay
Start-Sleep 1
New-Item -ItemType Directory -Force $folder, $data | Out-Null
Copy-Item $File $exe -Force
# Only the service account and administrators may read the data.
icacls $data /inheritance:r /grant '*S-1-5-19:(OI)(CI)M' '*S-1-5-18:(OI)(CI)F' '*S-1-5-32-544:(OI)(CI)F' | Out-Null

$action = New-ScheduledTaskAction -Execute $exe -Argument "-data `"$data`""
$when = New-ScheduledTaskTrigger -AtStartup
$who = New-ScheduledTaskPrincipal -UserId 'S-1-5-19' -LogonType ServiceAccount # LOCAL SERVICE: no rights beyond its own folder
$how = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -ExecutionTimeLimit 0 -RestartCount 999 -RestartInterval (New-TimeSpan -Minutes 1) -Hidden
Register-ScheduledTask -TaskName $task -Action $action -Trigger $when -Principal $who -Settings $how -Force | Out-Null
Get-NetFirewallRule -Group $task -ErrorAction SilentlyContinue | Remove-NetFirewallRule
New-NetFirewallRule -DisplayName "$task (TCP)" -Group $task -Direction Inbound -Program $exe -Protocol TCP -LocalPort 8443, 3478 -Action Allow | Out-Null
New-NetFirewallRule -DisplayName "$task (UDP)" -Group $task -Direction Inbound -Program $exe -Protocol UDP -LocalPort 3478, '49160-49259' -Action Allow | Out-Null
Start-ScheduledTask -TaskName $task
Start-Sleep 3
if (-not (Get-Process relay -ErrorAction SilentlyContinue | Where-Object Path -eq $exe)) { throw 'The server did not start. Run it once by hand to see why: & "' + $exe + '" -data "' + $data + '"' }
''
'The server runs. Open this invitation on the first phone:'
& $exe invite -admin -data $data
''
"More invitations: & '$exe' invite -data '$data'"
