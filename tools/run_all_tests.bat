@echo off
REM Ant Container — Run all host tests (Windows)
setlocal
cd /d "%~dp0.."
python tools\run_all_tests.py
endlocal
