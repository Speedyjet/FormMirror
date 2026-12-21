@echo off
rem Double-click to let Claude control the phone over Wi-Fi ADB. Close the window to stop.
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0adb-bridge.ps1" %*
