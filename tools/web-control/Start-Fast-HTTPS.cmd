@echo off
powershell.exe -NoLogo -NoProfile -ExecutionPolicy RemoteSigned -File "%~dp0Enable-Fast-HTTPS.ps1"
if errorlevel 1 pause
