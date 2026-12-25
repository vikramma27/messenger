# Puts the service back from nothing: after a lost computer, a lost or closed Cloudflare account, or a broken service.
#   scripts\recover.ps1                              deploy anew, set the secrets anew, check the stored part
#   scripts\recover.ps1 BACKUP.json PRIVATE.jwk      the same, then put the accounts of that backup back
# Needs Node 22 or newer and a copy of this repository (git clone). Asks for what is not in the environment:
#   CLOUDFLARE_API_TOKEN (needed), ADMIN_TOKEN (made new if empty), TURN_KEY_ID + TURN_KEY_TOKEN (optional),
#   BACKUP_KEY or the file backup-public.jwk beside PRIVATE.jwk (optional).
# What it changes: the Worker "private-relay" on the Cloudflare account of the token, its secrets, the address in
# brand.properties, and, when the GitHub command line is signed in, the repository secrets of the same names.
param([string]$Backup = '', [string]$PrivateKey = '')
$ErrorActionPreference = 'Stop'
if (-not (Get-Command node -ErrorAction SilentlyContinue)) { Write-Warning 'Missing: Node 22 or newer, https://nodejs.org'; exit 1 }
if (($Backup -eq '') -ne ($PrivateKey -eq '')) { 'Use: scripts\recover.ps1 [BACKUP.json PRIVATE.jwk]'; exit 1 }
if ($Backup) {
    if (-not (Test-Path $Backup) -or -not (Test-Path $PrivateKey)) { "$Backup or $PrivateKey is not there."; exit 1 }
    $Backup = (Resolve-Path $Backup).Path; $PrivateKey = (Resolve-Path $PrivateKey).Path
}
Set-Location (Join-Path $PSScriptRoot '..\cloud')
# Windows PowerShell takes a line on the error stream of a silenced program for a reason to stop; gh writes its ordinary words there.
function Test-Quiet([scriptblock]$what) { $ErrorActionPreference = 'Continue'; & $what *> $null; $LASTEXITCODE -eq 0 }
function Invoke-Node { & node @args; if ($LASTEXITCODE) { throw "Stopped at: node $args" } }

if (-not $env:CLOUDFLARE_API_TOKEN) {
    $s = Read-Host 'Cloudflare API token (dashboard, My Profile, API Tokens, template "Edit Cloudflare Workers")' -AsSecureString
    $env:CLOUDFLARE_API_TOKEN = [Runtime.InteropServices.Marshal]::PtrToStringBSTR([Runtime.InteropServices.Marshal]::SecureStringToBSTR($s))
}
if (-not $env:CLOUDFLARE_API_TOKEN) { 'Without it nothing can be deployed.'; exit 1 }
'1/5 Parts of the service'; & npm.cmd ci --silent; if ($LASTEXITCODE) { exit 1 }
$madeAdmin = $false
if (-not $env:ADMIN_TOKEN) { $env:ADMIN_TOKEN = (& node recovery.mjs token); $madeAdmin = $true }
if (-not $env:BACKUP_KEY -and $PrivateKey) {
    $pub = Join-Path (Split-Path $PrivateKey) 'backup-public.jwk'
    if (Test-Path $pub) { $env:BACKUP_KEY = [IO.File]::ReadAllText($pub) }
}
'2/5 The optional parts, before anything changes'
& node integrations.mjs; if ($LASTEXITCODE) { 'Put the part marked BAD right, or leave its value empty, then run this again. Nothing was changed.'; exit 1 }
'3/5 Types'; & npm.cmd run check --silent; if ($LASTEXITCODE) { exit 1 }
'4/5 Deploy, secrets and the stored part'; Invoke-Node deploy.mjs
$hostName = (@(Get-Content ..\brand.properties) -match '^server=' -replace '^server=', '') | Select-Object -First 1
Invoke-Node recovery.mjs check $hostName
if ($Backup) { '5/5 The backup'; Invoke-Node recovery.mjs restore $Backup $PrivateKey $hostName } else { '5/5 No backup given: the service starts empty.' }

$gh = Get-Command gh -ErrorAction SilentlyContinue
$signedIn = $gh -and (Test-Quiet { & gh auth status })
if ($signedIn) {
    foreach ($k in 'CLOUDFLARE_API_TOKEN', 'ADMIN_TOKEN', 'TURN_KEY_ID', 'TURN_KEY_TOKEN', 'BACKUP_KEY') {
        $v = [Environment]::GetEnvironmentVariable($k)
        if ($v -and (Test-Quiet { $v | & gh secret set $k })) { "repository secret $k set" }
    }
} elseif ($madeAdmin) {
    'A new operator token was made. Keep it in your password manager and set it as the repository secret ADMIN_TOKEN:'
    $env:ADMIN_TOKEN
}
''
& git diff --quiet -- ..\brand.properties
if ($LASTEXITCODE -eq 0) { "The address stayed https://${hostName}: the phones go on as before." }
else { "The address is new: https://$hostName. Commit brand.properties and push; the workflow Build makes the app with it. Install it over the old app on each phone." }
if (-not $Backup) { 'No accounts were put back: each phone says that the service no longer knows its account and offers to open a new one with its chats.' }
