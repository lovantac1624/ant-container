param([string]$Domain, [string]$Sub = 'ant', [string]$TunnelName = 'ant-container')

# One-time setup for a NAMED Cloudflare Tunnel with a fixed hostname
# (https://<Sub>.<Domain>), so the Ant Container server address never changes
# again: quick-tunnel addresses are random on every restart, a named tunnel
# keeps the same address forever. After this runs once, Start-Ant-All.cmd
# uses the named tunnel automatically and the app needs the address set once.
$ErrorActionPreference = 'Stop'
$here = $PSScriptRoot

$cf = $null
if (Test-Path -LiteralPath (Join-Path $here 'cloudflared.exe')) {
    $cf = Join-Path $here 'cloudflared.exe'
} elseif (Get-Command cloudflared -ErrorAction SilentlyContinue) {
    $cf = 'cloudflared'
}
if (-not $cf) {
    Write-Host 'Khong tim thay cloudflared.exe. Dat file cloudflared.exe canh file nay roi chay lai.'
    exit 1
}

if (-not $Domain) {
    $Domain = Read-Host 'Nhap ten mien cua ban (vi du: example.com)'
}
$Domain = $Domain.Trim().TrimStart('.')
if ($Domain -notmatch '^[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}$') {
    Write-Host "Ten mien khong hop le: $Domain"
    exit 1
}
$hostname = "$Sub.$Domain"
$cfDir = Join-Path $env:USERPROFILE '.cloudflared'
$cert = Join-Path $cfDir 'cert.pem'

# 1) Cloudflare account login (browser opens; pick the domain). Skipped when
# the certificate already exists.
if (-not (Test-Path -LiteralPath $cert)) {
    Write-Host 'Trinh duyet se mo trang Cloudflare: dang nhap va chon ten mien cua ban.'
    & $cf tunnel login
    if (-not (Test-Path -LiteralPath $cert)) {
        Write-Host 'Chua dang nhap xong. Chay lai file nay sau khi chon ten mien tren trinh duyet.'
        exit 1
    }
}

# 2) Create the tunnel if it does not exist yet.
$list = (& $cf tunnel list 2>$null) -join "`n"
if ($list -notmatch [regex]::Escape($TunnelName)) {
    Write-Host "Dang tao tunnel $TunnelName..."
    & $cf tunnel create $TunnelName | Out-Host
    $list = (& $cf tunnel list 2>$null) -join "`n"
}
if ($list -notmatch "(?m)^([0-9a-fA-F-]{36})\s+$([regex]::Escape($TunnelName))\b") {
    Write-Host 'Khong tim thay tunnel sau khi tao. Kiem tra lai tai khoan Cloudflare.'
    exit 1
}
$tunnelId = $Matches[1]
$credFile = Join-Path $cfDir "$tunnelId.json"

# 3) Point the hostname at the tunnel (idempotent: an existing record for
# this tunnel is fine).
Write-Host "Dang tro $hostname ve tunnel..."
& $cf tunnel route dns $TunnelName $hostname 2>&1 | Out-Host

# 4) Save the run config + hostname next to the launchers; Start-Ant-All.cmd
# picks the named tunnel up from these files.
$configPath = Join-Path $here 'ant-tunnel-config.yml'
$credYaml = $credFile -replace '\\', '/'
@"
tunnel: $TunnelName
credentials-file: $credYaml
ingress:
  - hostname: $hostname
    service: http://127.0.0.1:8080
  - service: http_status:404
"@ | Set-Content -LiteralPath $configPath -Encoding ascii
Set-Content -LiteralPath (Join-Path $here 'ant-tunnel-host.txt') -Value $hostname -Encoding ascii

Write-Host ''
Write-Host '================ XONG ================'
Write-Host "Dia chi web co dinh: https://$hostname"
Write-Host 'Nhap dia chi nay MOT LAN vao o may chu trong Ant Container (Dieu khien tren web).'
Write-Host 'Tu nay Start-Ant-All.cmd se dung dia chi nay mai mai, khoi dong lai khong doi nua.'
