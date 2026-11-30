@echo off
setlocal
title Ant Container - Cai dat duong dan co dinh (chi chay 1 lan)
cd /d "%~dp0"
powershell.exe -NoLogo -NoProfile -ExecutionPolicy Bypass -File "%~dp0Setup-Ant-Tunnel.ps1"
echo.
pause
endlocal
