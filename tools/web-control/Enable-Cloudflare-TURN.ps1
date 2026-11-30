$ErrorActionPreference = 'Stop'

$launcher = Join-Path $PSScriptRoot 'Start-Ant-Web-Control.cmd'
$relayPath = Join-Path $PSScriptRoot 'ant-web-control.exe'
if (-not (Test-Path -LiteralPath $relayPath -PathType Leaf)) {
    $relayPath = Join-Path $PSScriptRoot '..\..\build\web-control\ant-web-control.exe'
}
$relayPath = (Resolve-Path -LiteralPath $relayPath).Path

Write-Host 'Configure Cloudflare Realtime TURN for Ant Container.'
Write-Host 'After the configuration is validated, this restarts the local relay. Keep cloudflared running.'
$keyId = (Read-Host 'Cloudflare TURN Token ID').Trim()
if ($keyId -notmatch '^[A-Fa-f0-9]{32}$') {
    throw 'Invalid TURN Token ID. Use the ID of the Realtime TURN key.'
}
$secureToken = Read-Host 'Cloudflare TURN API token' -AsSecureString
if ($secureToken.Length -eq 0) {
    throw 'A Cloudflare TURN API token is required.'
}

try {
    $token = ([Net.NetworkCredential]::new('', $secureToken)).Password
    $result = Invoke-RestMethod -Method Post `
        -Uri "https://rtc.live.cloudflare.com/v1/turn/keys/$keyId/credentials/generate-ice-servers" `
        -Headers @{ Authorization = "Bearer $token" } `
        -ContentType 'application/json' -Body '{"ttl":3600}' -TimeoutSec 15
} catch {
    throw 'Could not create TURN credentials. Check the Realtime TURN Token ID and API token.'
} finally {
    $token = $null
    $secureToken.Dispose()
}

$tlsUrl = 'turns:turn.cloudflare.com:443?transport=tcp'
$turn = @($result.iceServers | Where-Object {
    $_.urls -contains $tlsUrl -and $_.username -and $_.credential
})
if ($turn.Count -ne 1) {
    throw 'The response did not contain one valid Cloudflare TURN TLS endpoint.'
}
$ice = ConvertTo-Json -InputObject @(@{
    urls = @($tlsUrl)
    username = $turn[0].username
    credential = $turn[0].credential
}) -Depth 4 -Compress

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

$previousIce = $env:ANT_WEB_ICE_SERVERS
$env:ANT_WEB_ICE_SERVERS = $ice
try {
    Write-Host 'Starting Ant Container with TURN over TLS port 443. Create a fresh control link in the app.'
    & $launcher
    exit $LASTEXITCODE
} finally {
    $env:ANT_WEB_ICE_SERVERS = $previousIce
}
