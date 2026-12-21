@echo off
rem Double-click, then squat in front of the phone for 60 s: writes FPS, inference time and reps to deploy-results\perf.txt.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0collect-perf.ps1" %*
pause
