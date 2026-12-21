# Lets Claude drive the phone over Wi-Fi ADB while this window is open.
# Claude drops request-*.txt files into tools\adb-bridge; each is run and answered with response-*.txt.
#   plain line          -> adb shell <line>
#   @screencap          -> screenshot saved as screen-<id>.png
#   @adb <args>         -> adb <args> (for example: logcat -d -s FormMirror)
#   @tool <name> [args] -> runs tools\<name>.ps1, one of: deploy-to-phone, collect-perf
#                          (args are limited to -SkipBuild, -FromCi, -Seconds <n>)
# Close this window to stop.
param([string]$PhoneAddress)

. (Join-Path $PSScriptRoot "_common.ps1")
$bridgeFolder = Join-Path $PSScriptRoot "adb-bridge"
New-Item -ItemType Directory -Force -Path $bridgeFolder | Out-Null
Remove-Item (Join-Path $bridgeFolder "*") -Force -ErrorAction SilentlyContinue

function Invoke-Process([string]$fileName, [string[]]$arguments, [int]$timeoutSeconds) {
    $startInfo = New-Object System.Diagnostics.ProcessStartInfo
    $startInfo.FileName = $fileName
    $startInfo.Arguments = ($arguments | ForEach-Object { if ($_ -match '[\s"]') { '"' + ($_ -replace '"', '\"') + '"' } else { $_ } }) -join ' '
    $startInfo.UseShellExecute = $false
    $startInfo.RedirectStandardInput = $true   # closed at once: "Read-Host" prompts return immediately
    $startInfo.RedirectStandardOutput = $true
    $startInfo.RedirectStandardError = $true
    $startInfo.StandardOutputEncoding = [System.Text.Encoding]::UTF8
    $process = [System.Diagnostics.Process]::Start($startInfo)
    $process.StandardInput.Close()
    $outputTask = $process.StandardOutput.ReadToEndAsync()
    $errorTask = $process.StandardError.ReadToEndAsync()
    if (-not $process.WaitForExit($timeoutSeconds * 1000)) {
        $process.Kill()
        return "TIMEOUT after $timeoutSeconds s`n" + $outputTask.Result + $errorTask.Result
    }
    return $outputTask.Result + $errorTask.Result + "`n[exit $($process.ExitCode)]"
}

$allowedTools = @("deploy-to-phone", "collect-perf")
$allowedArgs = '^(-SkipBuild|-FromCi|-Seconds|\d{1,4})$'

function Invoke-Tool([string]$line) {
    $parts = $line -split '\s+'
    $name = $parts[0]
    if ($allowedTools -notcontains $name) { return "unknown tool $name (allowed: $($allowedTools -join ', '))" }
    $extra = @($parts | Select-Object -Skip 1 | Where-Object { $_ })
    foreach ($a in $extra) { if ($a -notmatch $allowedArgs) { return "argument not allowed: $a" } }
    $arguments = @("-NoProfile", "-ExecutionPolicy", "Bypass", "-File", (Join-Path $PSScriptRoot "$name.ps1"), "-PhoneAddress", $script:Phone) + $extra
    return Invoke-Process "powershell.exe" $arguments (20 * 60)
}

$c = Connect-Phone (Resolve-PhoneAddress $PhoneAddress)
$script:Phone = $c.Address
Set-Content -Path (Join-Path $bridgeFolder "status.txt") -Value "ready $($script:Phone)`n$($c.Output)" -Encoding utf8
Write-Host "ADB bridge ready for $($script:Phone). Close this window to stop."

while ($true) {
    $requests = Get-ChildItem -Path $bridgeFolder -Filter "request-*.txt" | Sort-Object Name
    foreach ($request in $requests) {
        $requestId = $request.BaseName.Substring("request-".Length)
        $command = (Get-Content -Path $request.FullName -Raw -Encoding utf8).Trim()
        Write-Host "> $command"
        if ($command -eq "@screencap") {
            Save-Screenshot $script:Phone (Join-Path $bridgeFolder "screen-$requestId.png")
            $result = "saved screen-$requestId.png"
        }
        elseif ($command.StartsWith("@tool ")) {
            $result = Invoke-Tool $command.Substring(6).Trim()
        }
        elseif ($command.StartsWith("@adb ")) {
            $result = Invoke-Process $script:Adb (@("-s", $script:Phone) + ($command.Substring(5) -split ' ')) 60
        }
        else {
            $result = Invoke-Process $script:Adb @("-s", $script:Phone, "shell", $command) 60
        }
        Set-Content -Path (Join-Path $bridgeFolder "response-$requestId.txt") -Value $result -Encoding utf8
        Remove-Item -Path $request.FullName -Force
    }
    Start-Sleep -Milliseconds 300
}
