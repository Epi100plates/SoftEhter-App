# Builds the SoftEtherVPN Android app with the local toolchain.
# Usage: pwsh -File scripts\build-android.ps1 [-Triplet x64-android] [-Task assembleDebug] [-ExtraArgs @('--stacktrace')]
param(
  [string]$Triplet = "x64-android",
  [string]$Task = "assembleDebug",
  [string[]]$ExtraArgs = @()
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot

$env:JAVA_HOME        = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME     = "$env:LOCALAPPDATA\Android\Sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:ANDROID_NDK_HOME = "$env:ANDROID_HOME\ndk\30.0.16248370"
$env:ANDROID_NDK_ROOT = $env:ANDROID_NDK_HOME
$env:VCPKG_ROOT       = "$root\work\vcpkg"
$env:PATH = "$env:JAVA_HOME\bin;$env:PATH"

$proj = "$root\SoftEtherVPN\SoftEtherVPN-Android"
Push-Location $proj
try {
  & .\gradlew.bat --console=plain $Task "-Pvcpkg.root=$($env:VCPKG_ROOT)" "-Pvcpkg.triplet=$Triplet" @ExtraArgs
  exit $LASTEXITCODE
} finally {
  Pop-Location
}
