@echo off
setlocal
title Ant Container - Khoi dong 1 click
cd /d "%~dp0"

rem 1) Relay + TURN tu lam moi (cua so rieng, thu nho).
start "Ant Web Control" /min cmd /c "Start-Ant-Web-Control.cmd"

rem 2) Cho relay nghe cong 8080.
powershell.exe -NoLogo -NoProfile -Command "for ($i = 0; $i -lt 60; $i++) { try { $r = Invoke-WebRequest -UseBasicParsing -Uri 'http://127.0.0.1:8080/' -TimeoutSec 2; if ($r.StatusCode -eq 200) { exit 0 } } catch {}; Start-Sleep -Seconds 1 }; exit 1"
if errorlevel 1 (
    echo Khong khoi dong duoc may chu cuc bo. Kiem tra cua so Ant Web Control.
    pause
    exit /b 1
)

rem 3) Duong dan Cloudflare (neu co cloudflared canh file nay hoac trong PATH).
set "CF="
if exist "%~dp0cloudflared.exe" set "CF=%~dp0cloudflared.exe"
if not defined CF (
    where cloudflared >nul 2>nul
    if not errorlevel 1 set "CF=cloudflared"
)
if defined CF (
    if exist "%~dp0ant-tunnel-config.yml" (
        rem Duong dan co dinh (named tunnel): dia chi khong doi khi khoi dong lai.
        rem --protocol http2: QUIC (UDP) hay dut doan gay loi 530 tung luc.
        start "Ant Tunnel" /min "%CF%" tunnel --protocol http2 --config "%~dp0ant-tunnel-config.yml" run ant-container
    ) else (
        del /q "%~dp0cloudflared.log" 2>nul
        start "Ant Tunnel" /min "%CF%" tunnel --protocol http2 --url http://127.0.0.1:8080 --logfile "%~dp0cloudflared.log" --loglevel info
    )
) else (
    echo Khong tim thay cloudflared. Dat cloudflared.exe canh file nay de co dia chi web cong khai.
)

rem 4) Bang trang thai: dia chi web + ma truy cap va duong dan cua tung vung.
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0Show-Ant-Status.ps1" -TunnelLog "%~dp0cloudflared.log"
endlocal
