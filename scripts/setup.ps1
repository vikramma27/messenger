# Prepares a Windows computer for work on this project, tests everything and builds a debug app.
# scripts\setup.ps1 quick: without the tests of the app, which take about an hour on one computer.
param([string]$How = '')
$ErrorActionPreference = 'Stop'
Set-Location (Join-Path $PSScriptRoot '..')
$bad = $false
function Test-Tool($name, $what) { if (-not (Get-Command $name -ErrorAction SilentlyContinue)) { Write-Warning "Missing: $what"; $script:bad = $true } }
Test-Tool node 'Node 22 or newer, https://nodejs.org'
Test-Tool java 'JDK 21, https://adoptium.net'
$sdk = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif (Test-Path android\local.properties) { (@(Get-Content android\local.properties) -match '^sdk.dir=' -replace '^sdk.dir=', '' -replace '\\\\', '\' -replace '\\:', ':') | Select-Object -First 1 }
if (-not $sdk -or -not (Test-Path $sdk)) { Write-Warning 'Missing: Android command line tools, https://developer.android.com/studio#command-tools (then set ANDROID_HOME)'; $bad = $true }
if ($bad) { exit 1 }
foreach ($p in 'platforms;android-37.1', 'build-tools;36.1.0', 'ndk;29.0.14206865') {
    if (-not (Test-Path (Join-Path $sdk ($p -replace ';', '\')))) { & "$sdk\cmdline-tools\latest\bin\sdkmanager.bat" $p; if ($LASTEXITCODE) { exit 1 } }
}
if (-not (Test-Path android\local.properties)) { [IO.File]::WriteAllText("$PWD\android\local.properties", 'sdk.dir=' + ($sdk -replace '\\', '\\' -replace ':', '\:') + "`n") }
function Invoke-Step($folder, [scriptblock]$what) { Push-Location $folder; try { & $what; if ($LASTEXITCODE) { throw "Stopped: $what" } } finally { Pop-Location } }
Invoke-Step cloud { npm.cmd ci }
Invoke-Step cloud { npm.cmd run check }
Invoke-Step cloud { npm.cmd test }
if ($How -eq 'quick') { Invoke-Step android { .\gradlew.bat :app:assembleDebug } }
else { Invoke-Step android { .\gradlew.bat :core:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug } }
''
'Ready. The app: android\app\build\outputs\apk\debug. The service on this computer: cd cloud; node dev-server.mjs serve --data DIR'
