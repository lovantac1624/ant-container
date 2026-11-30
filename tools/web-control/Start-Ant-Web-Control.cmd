@echo off
setlocal
set "ANT_WEB_TRANSPORT=webrtc"
set "ANT_WEB_BINARY=ant-web-control.exe"
if /i "%~1"=="https" set "ANT_WEB_TRANSPORT=https"
if /i "%~1"=="stream" (
    set "ANT_WEB_TRANSPORT=https"
    set "ANT_WEB_BINARY=ant-web-control-stream.exe"
)
set "ANT_WEB_EXE=%~dp0%ANT_WEB_BINARY%"
if not exist "%ANT_WEB_EXE%" set "ANT_WEB_EXE=%~dp0..\..\build\web-control\%ANT_WEB_BINARY%"
if not exist "%ANT_WEB_EXE%" (
    echo Khong tim thay %ANT_WEB_BINARY%. Dat hai file canh nhau.
    pause
    exit /b 1
)

powershell.exe -NoLogo -NoProfile -STA -Command ^
  "$ErrorActionPreference = 'Stop';" ^
  "Add-Type -AssemblyName System.Security; $keyDir = Join-Path $env:LOCALAPPDATA 'AntContainer\WebControl'; $keyFile = Join-Path $keyDir 'publisher-key.dpapi';" ^
  "function Get-PublisherKey { $bytes = [Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($keyFile), $null, 'CurrentUser'); [Text.Encoding]::ASCII.GetString($bytes) };" ^
  "$listener = New-Object Net.Sockets.TcpListener -ArgumentList ([Net.IPAddress]::Loopback),8080;" ^
  "try { $listener.Start() } catch {" ^
  "  try { $response = Invoke-WebRequest -UseBasicParsing -Uri 'http://127.0.0.1:8080/' -TimeoutSec 2; if ($response.Content -match 'Ant Container') { if (Test-Path -LiteralPath $keyFile) { Set-Clipboard -Value (Get-PublisherKey); Write-Host 'Ant Container dang chay. Da chep lai khoa tao phien vao clipboard.' } else { Write-Host 'Ant Container dang chay. Phien cu chua co khoa luu de chep lai.' }; exit 20 } } catch {};" ^
  "  Write-Host 'Cong 8080 dang duoc su dung. Kiem tra tien trinh dang nghe tren cong nay.'; exit 21" ^
  "} finally { $listener.Stop() };" ^
  "if (Test-Path -LiteralPath $keyFile) { $env:ANT_WEB_PUBLISHER_KEY = Get-PublisherKey } else {" ^
  "  $bytes = New-Object byte[] 32; $rng = [Security.Cryptography.RandomNumberGenerator]::Create();" ^
  "  try { $rng.GetBytes($bytes) } finally { $rng.Dispose() };" ^
  "  $env:ANT_WEB_PUBLISHER_KEY = [BitConverter]::ToString($bytes).Replace('-', '');" ^
  "  New-Item -ItemType Directory -Path $keyDir -Force | Out-Null;" ^
  "  [IO.File]::WriteAllBytes($keyFile, [Security.Cryptography.ProtectedData]::Protect([Text.Encoding]::ASCII.GetBytes($env:ANT_WEB_PUBLISHER_KEY), $null, 'CurrentUser'))" ^
  "};" ^
  "$turnFile = Join-Path $keyDir 'turn-credentials.dpapi';" ^
  "if (Test-Path -LiteralPath $turnFile) { try { $turnText = [Text.Encoding]::UTF8.GetString([Security.Cryptography.ProtectedData]::Unprotect([IO.File]::ReadAllBytes($turnFile), $null, 'CurrentUser')); $turnParts = $turnText -split '\|', 2; if ($turnParts.Count -eq 2) { $env:ANT_WEB_TURN_KEY_ID = $turnParts[0].Trim(); $env:ANT_WEB_TURN_API_TOKEN = $turnParts[1].Trim(); Write-Host 'Da bat Cloudflare TURN (tu lam moi) tu thong tin da luu.' } } catch { Write-Host 'Khong doc duoc thong tin TURN da luu.' } };" ^
  "if (-not $env:ANT_WEB_ICE_SERVERS) { $env:ANT_WEB_ICE_SERVERS = ConvertTo-Json -InputObject @(@{urls=@('stun:stun.cloudflare.com:3478')}) -Depth 4 -Compress };" ^
  "try { Set-Clipboard -Value $env:ANT_WEB_PUBLISHER_KEY; Write-Host 'Da chep khoa tao phien vao clipboard.' } catch { Write-Host 'Khong chep duoc khoa vao clipboard. Chay theo huong dan PowerShell trong README.'; exit 1 };" ^
  "& $env:ANT_WEB_EXE -transport $env:ANT_WEB_TRANSPORT; exit $LASTEXITCODE"

set "ANT_WEB_EXIT=%ERRORLEVEL%"
echo.
if "%ANT_WEB_EXIT%"=="20" (
    echo Nhan phim bat ky de dong cua so thu hai.
    pause >nul
    exit /b 0
)
if "%ANT_WEB_EXIT%"=="21" (
    echo Phien moi chua duoc khoi dong. Nhan phim bat ky de dong cua so.
    pause >nul
    exit /b 1
)
echo Cua so khoi dong da ket thuc. Nhan phim bat ky de dong cua so.
pause >nul
exit /b %ANT_WEB_EXIT%
