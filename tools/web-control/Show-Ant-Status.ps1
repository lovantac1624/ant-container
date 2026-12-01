param([string]$TunnelLog)

# Status board for the 1-click launcher: shows the public web address and
# every region's access code + direct link, refreshed as regions come online.
$ErrorActionPreference = 'SilentlyContinue'
Add-Type -AssemblyName System.Security

$keyFile = Join-Path $env:LOCALAPPDATA 'AntContainer\WebControl\publisher-key.dpapi'
if (-not (Test-Path -LiteralPath $keyFile)) {
    Write-Host 'Chua co khoa tao phien. Hay chay Start-Ant-Web-Control.cmd truoc.'
    exit 1
}
$keyBytes = [Security.Cryptography.ProtectedData]::Unprotect(
    [IO.File]::ReadAllBytes($keyFile), $null, 'CurrentUser')
$publisherKey = [Text.Encoding]::ASCII.GetString($keyBytes)
$headers = @{ Authorization = "Bearer $publisherKey" }
$base = 'http://127.0.0.1:8080'

# The server writes ant-admin.txt next to the EXECUTABLE, which in
# the repo layout is not this script's folder (the launcher falls
# back to ..\..\build\web-control). Admin-authenticated calls from
# this board (the public-URL post below) need that key, so look in
# both places.
function Get-AdminKey {
    foreach ($candidate in @(
        (Join-Path $PSScriptRoot 'ant-admin.txt'),
        (Join-Path $PSScriptRoot '..\..\build\web-control\ant-admin.txt'))) {
        if (Test-Path -LiteralPath $candidate) {
            $value = (Get-Content -LiteralPath $candidate -Raw).Trim()
            if ($value) { return $value }
        }
    }
    return $null
}

# Pre-create codes for all regions so they print immediately; the app
# receives the same code from the server when its standing share starts.
foreach ($region in 1..64) {
    try {
        Invoke-RestMethod -Method Post -Uri "$base/api/regions/code" -Headers $headers `
            -ContentType 'application/json' -TimeoutSec 3 `
            -Body (@{ region = $region } | ConvertTo-Json -Compress) | Out-Null
    } catch {}
}

$lastPostedUrl = $null
while ($true) {
    $address = $null
    # Named tunnel: the address is fixed, no log to parse.
    $hostFile = Join-Path $PSScriptRoot 'ant-tunnel-host.txt'
    if (Test-Path -LiteralPath $hostFile) {
        $fixedHost = (Get-Content -LiteralPath $hostFile -Raw).Trim()
        if ($fixedHost) { $address = "https://$fixedHost" }
    }
    if (-not $address -and $TunnelLog -and (Test-Path -LiteralPath $TunnelLog)) {
        $hit = Select-String -Path $TunnelLog -Pattern 'https://[a-z0-9-]+\.trycloudflare\.com' |
            Select-Object -Last 1
        if ($hit) { $address = $hit.Matches[0].Value }
    }
    # Tell the relay its public address (once per change): online
    # payment needs it for return URLs and the PayOS webhook, and
    # the tunnel address only exists after the relay has started.
    # The admin key (when the server has one) is what this endpoint
    # wants; the publisher key is the fallback.
    if ($address -and $address -ne $lastPostedUrl) {
        $postHeaders = $headers
        $adminKeyEarly = Get-AdminKey
        if ($adminKeyEarly) { $postHeaders = @{ Authorization = "Bearer $adminKeyEarly" } }
        try {
            Invoke-RestMethod -Method Post -Uri "$base/api/admin/public-url" -Headers $postHeaders `
                -ContentType 'application/json' -TimeoutSec 3 `
                -Body (@{ url = $address } | ConvertTo-Json -Compress) | Out-Null
            $lastPostedUrl = $address
        } catch {}
    }
    $regions = @()
    try {
        $regions = @((Invoke-RestMethod -Uri "$base/api/regions" -Headers $headers -TimeoutSec 3).regions)
    } catch {}

    Clear-Host
    Write-Host '================ ANT CONTAINER WEB CONTROL ================'
    if ($address) {
        Write-Host "Dia chi web: $address"
    } else {
        Write-Host 'Dia chi web: dang tao duong dan Cloudflare...'
    }
    $adminKey = Get-AdminKey
    if ($adminKey) { Write-Host "Khoa quan tri (dang nhap trang /admin): $adminKey" }
    $monitorFile = Join-Path $PSScriptRoot 'ant-monitor.txt'
    if (Test-Path -LiteralPath $monitorFile) {
        $monitorKey = (Get-Content -LiteralPath $monitorFile -Raw).Trim()
        if ($monitorKey) { Write-Host "Ma theo doi log (chi doc, cho Muse kiem tra): $monitorKey" }
    }
    Write-Host ''
    foreach ($entry in $regions) {
        # Skip untouched pre-created slots: a region counts once it is live
        # or the app has reported its name for it.
        if (-not $entry.live -and -not $entry.name) { continue }
        $name = if ($entry.name) { $entry.name } else { "Vung $($entry.region)" }
        $live = if ($entry.live) { 'DANG TRUC TUYEN' } else { 'chua mo trong app' }
        Write-Host "Vung $($entry.region) - $name [$live]"
        Write-Host "  Ma truy cap: $($entry.code)"
        if ($address) { Write-Host "  Duong dan:   $address/#code=$($entry.code)" }
    }
    Write-Host ''
    Write-Host 'Mo duong dan cua vung trong trinh duyet la dieu khien duoc ngay.'
    Write-Host 'Nhan Ctrl+C de dong bang trang thai (may chu van tiep tuc chay).'
    Start-Sleep -Seconds 20
}
