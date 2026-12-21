# Shared helpers for the FormMirror phone tools (Windows PowerShell 5.1+ / PowerShell 7).
# Phone address: -PhoneAddress, else $env:FORMMIRROR_PHONE, else tools\phone.txt (git-ignored), else asked once.

$script:PackageName = "com.formmirror.app"
$script:Activity = "com.formmirror.app/.MainActivity"
$script:RepoRoot = Split-Path -Parent $PSScriptRoot
$script:ResultsFolder = Join-Path $PSScriptRoot "deploy-results"
$script:PhoneFile = Join-Path $PSScriptRoot "phone.txt"
$script:LogTags = "FormMirror|PoseEngine|PoseAnalyzer|Speaker|AndroidRuntime|FATAL|tflite|MediaPipe|CameraX"

function Get-SdkDir {
    if ($env:ANDROID_HOME) { return $env:ANDROID_HOME }
    if ($env:ANDROID_SDK_ROOT) { return $env:ANDROID_SDK_ROOT }
    return "$env:LOCALAPPDATA\Android\Sdk"
}

$script:Adb = Join-Path (Get-SdkDir) "platform-tools\adb.exe"

function Resolve-PhoneAddress([string]$address) {
    if ($address) { return $address }
    if ($env:FORMMIRROR_PHONE) { return $env:FORMMIRROR_PHONE }
    if (Test-Path $script:PhoneFile) { return (Get-Content $script:PhoneFile -Raw).Trim() }
    $answer = Read-Host "Phone address from 'Wireless debugging' (for example 192.168.0.5:40549)"
    Set-Content -Path $script:PhoneFile -Value $answer -Encoding ascii
    return $answer
}

# Connects over Wi-Fi ADB. The wireless debugging port changes when it is toggled, so ask for a new one on failure.
function Connect-Phone([string]$address) {
    $out = & $script:Adb connect $address 2>&1 | Out-String
    if ($out -notmatch "connected") {
        $hostPart = $address.Split(":")[0]
        $port = Read-Host "Could not connect to $address. Port from the phone's 'Wireless debugging' screen"
        $address = "${hostPart}:$port"
        Set-Content -Path $script:PhoneFile -Value $address -Encoding ascii
        $out = & $script:Adb connect $address 2>&1 | Out-String
    }
    return @{ Address = $address; Output = $out.Trim() }
}

function Initialize-Results([switch]$Clean) {
    New-Item -ItemType Directory -Force -Path $script:ResultsFolder | Out-Null
    if ($Clean) { Remove-Item (Join-Path $script:ResultsFolder "*") -Recurse -Force -ErrorAction SilentlyContinue }
}

function Write-Summary([string]$line) {
    Write-Host $line
    Add-Content -Path (Join-Path $script:ResultsFolder "summary.txt") -Value $line -Encoding utf8
}

# Gradle needs a JDK; Android Studio ships one (jbr). Use it when JAVA_HOME is not set.
function Set-JavaHome {
    if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\java.exe")) { return }
    foreach ($candidate in @("$env:ProgramFiles\Android\Android Studio\jbr", "$env:LOCALAPPDATA\Programs\Android Studio\jbr")) {
        if (Test-Path "$candidate\bin\java.exe") { $env:JAVA_HOME = $candidate; return }
    }
}

function Save-Screenshot([string]$address, [string]$target) {
    & $script:Adb -s $address shell screencap -p /sdcard/formmirror-screen.png
    & $script:Adb -s $address pull /sdcard/formmirror-screen.png $target *>&1 | Out-Null
    & $script:Adb -s $address shell rm /sdcard/formmirror-screen.png
}

# Summarises the "perf" lines the app logs once per second: fps, inference time, delegate.
function Get-PerfSummary([string]$logFile) {
    $lines = Select-String -Path $logFile -Pattern "FormMirror.*perf fps=(\d+) inferenceMs=(\d+) delegate=(\S+)" -AllMatches
    if (-not $lines) { return "perf: no data (is a person in front of the camera?)" }
    $fps = @(); $inf = @(); $delegate = ""
    foreach ($m in $lines) {
        $g = $m.Matches[0].Groups
        $fps += [int]$g[1].Value; $inf += [int]$g[2].Value; $delegate = $g[3].Value
    }
    $sortedInf = $inf | Sort-Object
    $p95 = $sortedInf[[Math]::Min($sortedInf.Count - 1, [Math]::Floor($sortedInf.Count * 0.95))]
    $avgFps = [Math]::Round(($fps | Measure-Object -Average).Average, 1)
    $minFps = ($fps | Measure-Object -Minimum).Minimum
    return "perf: $($fps.Count) s sampled, fps avg $avgFps min $minFps, inference p95 $p95 ms, delegate $delegate"
}
