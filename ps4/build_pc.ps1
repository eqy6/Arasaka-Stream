# Version de test PC (même code que la PS4, SDL2 + WinHTTP), compilée avec llvm-mingw.
#   pwsh ps4\build_pc.ps1            -> build\pc\Arasaka.exe
#   pwsh ps4\build_pc.ps1 -Tests     -> build\test\*.exe
param([switch]$Tests)
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    $dev = $env:PS4_DEV ? $env:PS4_DEV : (Resolve-Path "$PSScriptRoot\..\..\ps4-dev").Path
    $cxx = (Get-ChildItem "$dev\mingw\*\bin\x86_64-w64-mingw32-clang++.exe" | Select-Object -First 1).FullName
    $sdl = (Get-ChildItem "$dev\sdl\SDL2-*\x86_64-w64-mingw32" | Select-Object -First 1).FullName
    if (-not $cxx -or -not $sdl) { throw "llvm-mingw ou SDL2 introuvable dans $dev" }
    New-Item -ItemType Directory -Force build\pc\obj, build\test | Out-Null
    # jeton TMDB lu dans local.properties, écrit dans build\gen (ignoré par Git), jamais affiché
    New-Item -ItemType Directory -Force build\gen | Out-Null
    $tok = (Get-Content ..\local.properties -ErrorAction Ignore | Where-Object { $_ -match '^tmdb\.token=' } | Select-Object -First 1) -replace '^tmdb\.token=', ''
    $head = "#define TMDB_TOKEN `"$($tok.Trim())`"`n"
    if (-not (Test-Path build\gen\tmdb_token.h) -or [IO.File]::ReadAllText("$PSScriptRoot\build\gen\tmdb_token.h") -ne $head) {
        [IO.File]::WriteAllText("$PSScriptRoot\build\gen\tmdb_token.h", $head)
    }
    if (-not $tok) { 'Attention : pas de jeton TMDB, affichage avec les images du site seulement.' }
    $flags = @('-std=gnu++17', '-O2', '-w', '-DSDL_MAIN_HANDLED', '-D_CRT_SECURE_NO_WARNINGS', "-I$sdl\include\SDL2", '-Isrc', '-Ibuild/gen')
    $libs = @("-L$sdl\lib", '-lSDL2', '-lwinhttp', '-lshell32', '-lgdi32', '-luser32', '-lwinmm', '-limm32', '-lole32',
        '-loleaut32', '-lversion', '-luuid', '-ladvapi32', '-lsetupapi', '-static')

    # objets : recompilés si la source ou un en-tête a changé
    $hdr = (Get-ChildItem src\*.h | Measure-Object LastWriteTime -Maximum).Maximum
    $todo = Get-ChildItem src\*.cpp | Where-Object {
        $o = Get-Item "build\pc\obj\$($_.BaseName).o" -ErrorAction Ignore
        -not $o -or $o.LastWriteTime -lt $_.LastWriteTime -or $o.LastWriteTime -lt $hdr
    }
    $root = $PSScriptRoot
    $bad = $todo | ForEach-Object -ThrottleLimit 6 -Parallel {
        Set-Location $using:root
        $f = $using:flags
        $out = & $using:cxx @f -c $_.FullName -o "build\pc\obj\$($_.BaseName).o" 2>&1 | Out-String
        if ($LASTEXITCODE) { "== $($_.Name)`n$out" }
    }
    if ($bad) { $bad; throw 'Compilation PC échouée.' }

    if (-not $Tests) {
        & $cxx (Get-ChildItem build\pc\obj\*.o).FullName -o build\pc\Arasaka.exe @libs
        if ($LASTEXITCODE) { throw 'Édition de liens PC échouée.' }
        "OK build\pc\Arasaka.exe"
        return
    }
    $objs = (Get-ChildItem build\pc\obj\*.o | Where-Object BaseName -notmatch '^(app|screens_.*|widgets)$').FullName
    foreach ($t in Get-ChildItem tests\*_test.cpp) {
        & $cxx @flags $t.FullName @objs -o "build\test\$($t.BaseName).exe" @libs
        if ($LASTEXITCODE) { throw "Test $($t.Name) non compilé." }
        "OK build\test\$($t.BaseName).exe"
    }
} finally { Pop-Location }
