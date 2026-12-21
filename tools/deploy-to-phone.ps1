# Builds FormMirror (or takes a ready APK), installs it on the phone over Wi-Fi ADB, launches it
# and collects evidence into tools\deploy-results: summary.txt, logcat.txt, phone-screen.png.
#   -SkipBuild       reinstall the last local build
#   -FromCi          download the newest APK built by GitHub Actions (needs the GitHub CLI 'gh')
#   -ApkPath <file>  install this APK
#   -Seconds <n>     how long to let the app run before collecting logs (default 20)
param(
    [string]$PhoneAddress,
    [switch]$SkipBuild,
    [switch]$FromCi,
    [string]$ApkPath,
    [int]$Seconds = 20
)

$ErrorActionPreference = "Continue"
. (Join-Path $PSScriptRoot "_common.ps1")
Initialize-Results -Clean
Set-Location $script:RepoRoot
$PhoneAddress = Resolve-PhoneAddress $PhoneAddress
Write-Summary "=== $(Get-Date -Format s) deploy FormMirror to $PhoneAddress"

# 1. Get an APK
if (-not $ApkPath) {
    if ($FromCi) {
        Write-Summary "--- download APK from CI"
        $ciFolder = Join-Path $script:ResultsFolder "ci-apk"
        gh run download -R Speedyjet/FormMirror -n formmirror-apk -D $ciFolder *>&1 | Out-File (Join-Path $script:ResultsFolder "download.log")
        $ApkPath = Get-ChildItem $ciFolder -Filter *.apk -Recurse | Select-Object -First 1 -ExpandProperty FullName
    } else {
        $ApkPath = Join-Path $script:RepoRoot "app\build\outputs\apk\release\app-release.apk"
        if (-not $SkipBuild) {
            Write-Summary "--- build"
            Set-JavaHome
            & .\gradlew.bat :app:assembleRelease *>&1 | Tee-Object -FilePath (Join-Path $script:ResultsFolder "build.log") | Out-Null
            if ($LASTEXITCODE -ne 0) { Write-Summary "BUILD FAILED (exit $LASTEXITCODE), see build.log"; exit 1 }
        }
    }
}
if (-not $ApkPath -or -not (Test-Path $ApkPath)) { Write-Summary "APK not found: $ApkPath"; exit 1 }
Write-Summary "apk: $ApkPath ($((Get-Item $ApkPath).LastWriteTime))"

# 2. Connect
$c = Connect-Phone $PhoneAddress
$PhoneAddress = $c.Address
Write-Summary $c.Output

# 3. Install and grant the camera permission so the first launch does not stop at the dialog
Write-Summary "--- install"
Write-Summary ((& $script:Adb -s $PhoneAddress install -r $ApkPath 2>&1 | Out-String).Trim())
& $script:Adb -s $PhoneAddress shell pm grant $script:PackageName android.permission.CAMERA

# 4. Launch (wake the screen first, otherwise the screenshot is black)
Write-Summary "--- launch, running $Seconds s"
& $script:Adb -s $PhoneAddress shell input keyevent KEYCODE_WAKEUP
& $script:Adb -s $PhoneAddress shell wm dismiss-keyguard
& $script:Adb -s $PhoneAddress shell svc power stayon true
& $script:Adb -s $PhoneAddress logcat -c
& $script:Adb -s $PhoneAddress shell am force-stop $script:PackageName
& $script:Adb -s $PhoneAddress shell am start -n $script:Activity *>&1 | Out-Null
Start-Sleep -Seconds $Seconds

# 5. Evidence
$processId = (& $script:Adb -s $PhoneAddress shell pidof $script:PackageName 2>&1 | Out-String).Trim()
if ($processId) { Write-Summary "process RUNNING, pid $processId" } else { Write-Summary "process NOT running (crashed or closed)" }
$logFile = Join-Path $script:ResultsFolder "logcat.txt"
& $script:Adb -s $PhoneAddress logcat -d -v time *>&1 | Select-String -Pattern $script:LogTags | Out-File -Encoding utf8 $logFile
Write-Summary (Get-PerfSummary $logFile)
$thermal = (& $script:Adb -s $PhoneAddress shell "dumpsys thermalservice | grep -m1 'Thermal Status'" 2>&1 | Out-String).Trim()
Write-Summary "thermal: $thermal"
Save-Screenshot $PhoneAddress (Join-Path $script:ResultsFolder "phone-screen.png")
& $script:Adb -s $PhoneAddress shell svc power stayon false
Write-Summary "=== done. Results: $script:ResultsFolder"
