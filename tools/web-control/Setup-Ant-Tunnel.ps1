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

# 1) Cloudflare account login (browser opens; pick the domain). Skipped
# when a usable certificate already exists. cloudflared keeps the
# certificate in its own config dir, which is NOT always
# %USERPROFILE%\.cloudflared (a custom HOME environment variable puts
# it elsewhere, and `tunnel login` then refuses to overwrite it), so
# ask cloudflared instead of guessing the path: listing tunnels only
# works with a valid certificate.
$list = (& $cf tunnel list 2>$null) -join "`n"
if ($LASTEXITCODE -ne 0) {
    Write-Host 'Trinh duyet se mo trang Cloudflare: dang nhap va chon ten mien cua ban.'
    & $cf tunnel login
    $list = (& $cf tunnel list 2>$null) -join "`n"
    if ($LASTEXITCODE -ne 0) {
        Write-Host 'Chua dang nhap xong. Chay lai file nay sau khi chon ten mien tren trinh duyet.'
        exit 1
    }
}

# 2) Create the tunnel if it does not exist yet.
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
# The credentials file lands in cloudflared's config dir, which (like
# the certificate above) follows HOME when one is set. Look in the
# candidate dirs instead of assuming %USERPROFILE%.
$credFile = $null
$credDirs = @($cfDir, (Join-Path (Get-Location) '.cloudflared'))
if ($env:HOME) { $credDirs = @((Join-Path $env:HOME '.cloudflared')) + $credDirs }
foreach ($dir in $credDirs) {
    $candidate = Join-Path $dir "$tunnelId.json"
    if (Test-Path -LiteralPath $candidate) { $credFile = $candidate; break }
}
if (-not $credFile) {
    # Last resort: walk up from this script's folder (a repo checkout
    # keeps .cloudflared near the drive's dev root on some machines).
    $ancestor = $here
    for ($i = 0; $i -lt 5 -and -not $credFile; $i++) {
        $candidate = Join-Path $ancestor ".cloudflared\$tunnelId.json"
        if (Test-Path -LiteralPath $candidate) { $credFile = $candidate; break }
        $parent = Split-Path $ancestor -Parent
        if (-not $parent -or $parent -eq $ancestor) { break }
        $ancestor = $parent
    }
}
if (-not $credFile) { $credFile = Join-Path $cfDir "$tunnelId.json" }

# 3) Point the hostname at the tunnel (idempotent: an existing record for
# this tunnel is fine). cloudflared logs to stderr, and with
# ErrorActionPreference=Stop PowerShell turns redirected native stderr
# into a terminating NativeCommandError even when the command succeeds —
# relax it for this call and judge by the exit code instead.
Write-Host "Dang tro $hostname ve tunnel..."
$prevEAP = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
& $cf tunnel route dns $TunnelName $hostname 2>&1 | Out-Host
$routeExit = $LASTEXITCODE
$ErrorActionPreference = $prevEAP
if ($routeExit -ne 0) {
    Write-Host "Canh bao: route dns tra ma $routeExit - neu ban ghi da ton tai tu lan chay truoc thi khong sao."
}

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
