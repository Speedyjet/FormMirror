# Measures FormMirror on the phone while you exercise in front of it (read-only: does not reinstall).
# Leaves the app running for -Seconds, then writes tools\deploy-results\perf.txt and perf-logcat.txt.
param([string]$PhoneAddress, [int]$Seconds = 60)

. (Join-Path $PSScriptRoot "_common.ps1")
Initialize-Results
$PhoneAddress = (Connect-Phone (Resolve-PhoneAddress $PhoneAddress)).Address
& $script:Adb -s $PhoneAddress logcat -c
Write-Host "Recording $Seconds s. Stand in front of the phone and squat."
Start-Sleep -Seconds $Seconds
$logFile = Join-Path $script:ResultsFolder "perf-logcat.txt"
& $script:Adb -s $PhoneAddress logcat -d -v time *>&1 | Select-String -Pattern $script:LogTags | Out-File -Encoding utf8 $logFile
$out = Join-Path $script:ResultsFolder "perf.txt"
& {
    "=== $(Get-Date -Format s) $PhoneAddress, $Seconds s"
    Get-PerfSummary $logFile
    "reps: " + ((Select-String -Path $logFile -Pattern "FormMirror.*rep ").Count)
    "thermal: " + (& $script:Adb -s $PhoneAddress shell "dumpsys thermalservice | grep -m1 'Thermal Status'" 2>&1 | Out-String).Trim()
    "memory: " + (& $script:Adb -s $PhoneAddress shell "dumpsys meminfo $script:PackageName | grep -m1 'TOTAL PSS'" 2>&1 | Out-String).Trim()
} | Out-File -Encoding utf8 $out
Get-Content $out
