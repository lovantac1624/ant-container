$ErrorActionPreference = 'Stop'

$launcher = Join-Path $PSScriptRoot 'Start-Ant-Web-Control.cmd'
$relayPath = Join-Path $PSScriptRoot 'ant-web-control.exe'
if (-not (Test-Path -LiteralPath $relayPath -PathType Leaf)) {
    $relayPath = Join-Path $PSScriptRoot '..\..\build\web-control\ant-web-control.exe'
}
$relayPath = (Resolve-Path -LiteralPath $relayPath).Path

Write-Host 'Configure Cloudflare Realtime TURN for Ant Container.'
Write-Host 'The key is saved encrypted on this PC; the relay then generates and refreshes'
Write-Host 'its own one-hour TURN credentials automatically. Keep cloudflared running.'
$keyId = (Read-Host 'Cloudflare TURN Token ID').Trim()
if ($keyId -notmatch '^[A-Fa-f0-9]{32}$') {
    throw 'Invalid TURN Token ID. Use the ID of the Realtime TURN key.'
}
$secureToken = Read-Host 'Cloudflare TURN API token' -AsSecureString
if ($secureToken.Length -eq 0) {
    throw 'A Cloudflare TURN API token is required.'
}

$token = ([Net.NetworkCredential]::new('', $secureToken)).Password
$secureToken.Dispose()
try {
    $result = Invoke-RestMethod -Method Post `
        -Uri "https://rtc.live.cloudflare.com/v1/turn/keys/$keyId/credentials/generate-ice-servers" `
        -Headers @{ Authorization = "Bearer $token" } `
        -ContentType 'application/json' -Body '{"ttl":3600}' -TimeoutSec 15
} catch {
    $token = $null
    throw 'Could not create TURN credentials. Check the Realtime TURN Token ID and API token.'
}

$tlsUrl = 'turns:turn.cloudflare.com:443?transport=tcp'
$turn = @($result.iceServers | Where-Object {
    $_.urls -contains $tlsUrl -and $_.username -and $_.credential
})
if ($turn.Count -ne 1) {
    throw 'The response did not contain one valid Cloudflare TURN TLS endpoint.'
}

# Persist the key ID and API token (DPAPI, current user) next to the saved
# publisher key, so Start-Ant-Web-Control.cmd enables TURN on every launch
# and the relay refreshes the one-hour credentials by itself.
Add-Type -AssemblyName System.Security
$keyDir = Join-Path $env:LOCALAPPDATA 'AntContainer\WebControl'
New-Item -ItemType Directory -Path $keyDir -Force | Out-Null
$plain = [Text.Encoding]::UTF8.GetBytes($keyId + '|' + $token)
try {
    $protected = [Security.Cryptography.ProtectedData]::Protect($plain, $null, 'CurrentUser')
    [IO.File]::WriteAllBytes((Join-Path $keyDir 'turn-credentials.dpapi'), $protected)
} finally {
    [Array]::Clear($plain, 0, $plain.Length)
}
Write-Host 'Saved the TURN key (encrypted) for future launches.'

$listeners = @(Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue)
foreach ($entry in $listeners) {
    $process = Get-Process -Id $entry.OwningProcess
    if ($entry.LocalAddress -ne '127.0.0.1' -or $process.Path -ne $relayPath) {
        throw 'Port 8080 is occupied by another program. That program has been left running.'
    }
}
foreach ($relayId in ($listeners | Select-Object -ExpandProperty OwningProcess -Unique)) {
    $process = Get-Process -Id $relayId
    if ($process.Path -ne $relayPath) {
        throw 'The process on port 8080 changed. Run this script again.'
    }
    Stop-Process -InputObject $process
    if (-not $process.WaitForExit(5000)) {
        throw 'The previous Ant Container relay is still stopping.'
    }
}

$previousKeyId = $env:ANT_WEB_TURN_KEY_ID
$previousApiToken = $env:ANT_WEB_TURN_API_TOKEN
$env:ANT_WEB_TURN_KEY_ID = $keyId
$env:ANT_WEB_TURN_API_TOKEN = $token
try {
    Write-Host 'Starting Ant Container with TURN over TLS port 443 (auto-refreshing credentials).'
    & $launcher
    exit $LASTEXITCODE
} finally {
    $env:ANT_WEB_TURN_KEY_ID = $previousKeyId
    $env:ANT_WEB_TURN_API_TOKEN = $previousApiToken
    $token = $null
}
