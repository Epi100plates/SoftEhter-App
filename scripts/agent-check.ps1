# Serialized Gradle check for parallel work: one Gradle run at a time per
# project directory, so a compile from one worker never collides with another.
#
#   powershell -File scripts\agent-check.ps1                          # :app:compileDebugKotlin
#   powershell -File scripts\agent-check.ps1 -Task testDebugUnitTest  # unit tests
#   powershell -File scripts\agent-check.ps1 -Task assembleDebug      # full APK
#
# Acquires work\gradle.lock first (waits up to 20 min), prints the tail of the
# log, exits with the Gradle exit code.
param(
  [string]$Task = "compileDebugKotlin",
  [string]$Triplet = "x64-android",
  [int]$Tail = 80
)
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$lock = "$root\work\gradle.lock"

$env:JAVA_HOME        = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME     = "$env:LOCALAPPDATA\Android\Sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:ANDROID_NDK_HOME = "$env:ANDROID_HOME\ndk\30.0.16248370"
$env:ANDROID_NDK_ROOT = $env:ANDROID_NDK_HOME
$env:VCPKG_ROOT       = "$root\work\vcpkg"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

$deadline = (Get-Date).AddMinutes(20)
$handle = $null
while (-not $handle) {
  try {
    $handle = [System.IO.File]::Open($lock, 'CreateNew', 'Write', 'None')
  } catch {
    if ((Get-Date) -gt $deadline) { throw "timed out waiting for $lock" }
    Start-Sleep -Seconds 3
  }
}

$log = "$root\work\check-$(Get-Date -Format 'HHmmss')-$PID.log"
try {
  Push-Location "$root\SoftEtherVPN\SoftEtherVPN-Android"
  try {
    & .\gradlew.bat --console=plain $Task "-Pvcpkg.root=$($env:VCPKG_ROOT)" "-Pvcpkg.triplet=$Triplet" *> $log
    $rc = $LASTEXITCODE
  } finally {
    Pop-Location
  }
  "=== $Task exit $rc (log: $log) ==="
  Get-Content $log -Tail $Tail
  exit $rc
} finally {
  if ($handle) { $handle.Close(); Remove-Item $lock -Force -ErrorAction SilentlyContinue }
}
