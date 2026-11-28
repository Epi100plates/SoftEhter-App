# Builds the host (x64 Windows) hamcorebuilder and generates the hamcore.se2
# asset the Android app loads at runtime. Upstream's Android CMake path never
# produces it (the Android hamcorebuilder binary cannot run on the build host),
# so the archive is generated here with a host build of the same sources.
#
# Usage: powershell -File scripts\gen-hamcore.ps1
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$repo = "$root\SoftEtherVPN"
$work = "$root\work\hamcore-host"
$vcpkg = "$root\work\vcpkg"
$vcvars = "C:\Program Files (x86)\Microsoft Visual Studio\2022\BuildTools\VC\Auxiliary\Build\vcvars64.bat"

New-Item -ItemType Directory -Force -Path $work, "$work\obj\lib", "$work\obj\app" | Out-Null

# Host zlib (Hamcore.c compresses each entry); vcpkg provides the import library.
& "$vcpkg\vcpkg.exe" install zlib:x64-windows --triplet x64-windows 2>&1 |
    Select-Object -Last 2
$zlib = Get-ChildItem "$vcpkg\installed\x64-windows\lib\*.lib" -ErrorAction SilentlyContinue |
    Select-Object -First 1
if (-not $zlib) { throw "zlib import library (x64-windows) not found in the vcpkg installed tree" }

$cflags = @(
    "/nologo", "/O2", "/W1",
    "/D_CRT_SECURE_NO_WARNINGS", "/DOS_WINDOWS",
    "/I$repo\src\libhamcore\include", "/I$repo\3rdparty\tinydir",
    "/I$vcpkg\installed\x64-windows\include"
)

# Two FileSystem.c files exist (libhamcore's Ham_File* layer and the builder's
# directory enumerator), so they are compiled into separate object folders.
$libSources = @("$repo\src\libhamcore\Hamcore.c", "$repo\src\libhamcore\FileSystem.c",
    "$repo\src\libhamcore\Memory.c")
$appSources = @("$repo\src\hamcorebuilder\main.c", "$repo\src\hamcorebuilder\FileSystem.c")

Push-Location $work
try {
    cmd /c "`"$vcvars`" >nul && cl.exe $($cflags -join ' ') /c /Fo$work\obj\lib\ $($libSources -join ' ')"
    if ($LASTEXITCODE -ne 0) { throw "cl.exe (libhamcore) failed with exit code $LASTEXITCODE" }
    cmd /c "`"$vcvars`" >nul && cl.exe $($cflags -join ' ') /c /Fo$work\obj\app\ $($appSources -join ' ')"
    if ($LASTEXITCODE -ne 0) { throw "cl.exe (hamcorebuilder) failed with exit code $LASTEXITCODE" }
    cmd /c "`"$vcvars`" >nul && link.exe /nologo /OUT:$work\hamcorebuilder.exe $work\obj\app\*.obj $work\obj\lib\*.obj `"$($zlib.FullName)`""
    if ($LASTEXITCODE -ne 0) { throw "link.exe failed with exit code $LASTEXITCODE" }

    # vcpkg's x64-windows zlib is a DLL build; the import library needs it at run time.
    Copy-Item "$vcpkg\installed\x64-windows\bin\*.dll" $work -Force

    # Generate the archive from the repo's hamcore resources.
    & .\hamcorebuilder.exe "hamcore.se2" "$repo\src\bin\hamcore"
    if ($LASTEXITCODE -ne 0) { throw "hamcorebuilder failed with exit code $LASTEXITCODE" }
} finally {
    Pop-Location
}

$dst = "$repo\SoftEtherVPN-Android\app\src\main\assets"
New-Item -ItemType Directory -Force -Path $dst | Out-Null
Copy-Item "$work\hamcore.se2" "$dst\hamcore.se2" -Force
$f = Get-Item "$dst\hamcore.se2"
"hamcore.se2 written: $($f.FullName) ($([math]::Round($f.Length/1MB,2)) MB)"
