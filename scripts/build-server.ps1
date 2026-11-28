# Builds SoftEther VPN Server + vpncmd for the Windows host out of the same
# source tree the Android client uses, so the end-to-end tunnel test talks to a
# real server of the same release and protocol lineage.
#
#   powershell -File scripts\build-server.ps1
# Native tools (vcvars, cl) write notes to stderr while succeeding, so stderr must
# not abort the script: failures are detected through exit codes instead.
$ErrorActionPreference = "Continue"
$root = Split-Path -Parent $PSScriptRoot
$repo = "$root\SoftEtherVPN"
$vcpkg = "$root\work\vcpkg"
$installed = "$root\work\vcpkg-host"
$build = "$root\work\server-build"
$vcvars = "C:\Program Files (x86)\Microsoft Visual Studio\2022\BuildTools\VC\Auxiliary\Build\vcvars64.bat"
$cmake = "$env:LOCALAPPDATA\Android\Sdk\cmake\4.1.2\bin\cmake.exe"
$ninja = "$env:LOCALAPPDATA\Android\Sdk\cmake\4.1.2\bin\ninja.exe"

New-Item -ItemType Directory -Force -Path $build | Out-Null

$cfg = @(
    "`"$cmake`" -S `"$repo`" -B `"$build`" -G Ninja",
    "-DCMAKE_BUILD_TYPE=Release",
    "-DCMAKE_MAKE_PROGRAM=`"$ninja`"",
    "-DCMAKE_TOOLCHAIN_FILE=`"$vcpkg/scripts/buildsystems/vcpkg.cmake`"",
    "-DVCPKG_TARGET_TRIPLET=x64-windows",
    "-DVCPKG_INSTALLED_DIR=`"$installed`"",
    "-DVCPKG_MANIFEST_DIR=`"$repo`"",
    "-DBUILD_NUMBER=5192",
    # 3rdparty/BLAKE2/sse checks __SSE2__, which MSVC never defines (x64 implies
    # SSE2): the host build needs it spelled out, clang defines it by itself.
    "-DCMAKE_C_FLAGS=`"/D__SSE2__`"",
    "-DCMAKE_CXX_FLAGS=`"/D__SSE2__`""
) -join " "

$buildCmd = @(
    "`"$cmake`" --build `"$build`" --target vpnserver vpncmd"
) -join " "

Push-Location $repo
try {
    cmd /c "`"$vcvars`" >nul && $cfg" 2>&1 | Tee-Object -FilePath "$root\work\server-configure.log" | Select-Object -Last 5
    if ($LASTEXITCODE -ne 0) { throw "cmake configure failed ($LASTEXITCODE)" }
    cmd /c "`"$vcvars`" >nul && $buildCmd" 2>&1 | Tee-Object -FilePath "$root\work\server-build.log" | Select-Object -Last 5
    if ($LASTEXITCODE -ne 0) { throw "cmake build failed ($LASTEXITCODE), see work\server-build.log" }
} finally {
    Pop-Location
}

$exe = Get-ChildItem $build -Recurse -Filter vpnserver.exe | Select-Object -First 1
if (-not $exe) { throw "vpnserver.exe not found after the build" }
"vpnserver.exe: $($exe.FullName) ($([math]::Round($exe.Length/1MB,1)) MB)"
