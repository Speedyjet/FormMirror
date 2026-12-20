@echo off
rem Double-click to build, install and launch FormMirror on the phone and collect a log and a screenshot.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0deploy-to-phone.ps1" %*
pause
