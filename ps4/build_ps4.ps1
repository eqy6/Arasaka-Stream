# Compile l'app pour PS4 et fabrique build\ps4\Arasaka.pkg (OpenOrbis 0.5.4 + LLVM 18 + .NET).
# et les deux fichiers à publier sur GitHub : Arasaka-PS4-vX.Y.Z.pkg et sa fiche signée .txt (mises à jour dans l'app).
#   pwsh ps4\build_ps4.ps1        (la version est celle de src\update.h)
param()
$ErrorActionPreference = 'Stop'
Push-Location $PSScriptRoot
try {
    $dev = $env:PS4_DEV ? $env:PS4_DEV : (Resolve-Path "$PSScriptRoot\..\..\ps4-dev").Path
    $oo = "$dev\oo\OpenOrbis\PS4Toolchain"
    $llvm = "$dev\llvm\bin"
    $w = $oo.Replace('\', '/')
    $env:OO_PS4_TOOLCHAIN = $oo
    $env:DOTNET_ROOT = "$dev\dotnet"
    $env:DOTNET_ROLL_FORWARD = 'Major'
    $app = [regex]::Match([IO.File]::ReadAllText("$PSScriptRoot\src\update.h"), 'VERSION = "(\d+)\.(\d)\.(\d)"')
    if (-not $app.Success) { throw 'Version introuvable dans src\update.h (X.Y.Z, un chiffre pour Y et Z).' }
    $public = "$($app.Groups[1]).$($app.Groups[2]).$($app.Groups[3])"
    $Version = "$($app.Groups[1]).$($app.Groups[2])$($app.Groups[3])"      # format de la PS4 : 2.08
    $title = 'Arasaka'; $titleId = 'ARSK00001'; $contentId = 'IV0000-ARSK00001_00-ARASAKASTREAM000'
    function Invoke-Tool([string]$exe, [string[]]$a) {
        $out = & $exe @a 2>&1 | Out-String
        if ($LASTEXITCODE) { throw "$(Split-Path $exe -Leaf) a échoué ($LASTEXITCODE) :`n$out" }
        $out
    }
    New-Item -ItemType Directory -Force build\ps4\obj | Out-Null
    # jeton TMDB lu dans local.properties, écrit dans build\gen (ignoré par Git), jamais affiché
    New-Item -ItemType Directory -Force build\gen | Out-Null
    $tok = (Get-Content ..\local.properties -ErrorAction Ignore | Where-Object { $_ -match '^tmdb\.token=' } | Select-Object -First 1) -replace '^tmdb\.token=', ''
    $head = "#define TMDB_TOKEN `"$($tok.Trim())`"`n"
    if (-not (Test-Path build\gen\tmdb_token.h) -or [IO.File]::ReadAllText("$PSScriptRoot\build\gen\tmdb_token.h") -ne $head) {
        [IO.File]::WriteAllText("$PSScriptRoot\build\gen\tmdb_token.h", $head)
    }
    if (-not $tok) { 'Attention : pas de jeton TMDB, affichage avec les images du site seulement.' }

    $flags = @('--target=x86_64-pc-freebsd12-elf', '-fPIC', '-funwind-tables', '-fexceptions', '-fcxx-exceptions',
        '-std=gnu++17', '-O2', '-D__PS4__', '-isysroot', $w, '-isystem', "$w/include", '-isystem', "$w/include/c++/v1",
        "-I$w/include/SDL2", '-Ibuild/gen', '-w')
    $hdr = (Get-ChildItem src\*.h | Measure-Object LastWriteTime -Maximum).Maximum
    $todo = Get-ChildItem src\*.cpp | Where-Object {
        $o = Get-Item "build\ps4\obj\$($_.BaseName).o" -ErrorAction Ignore
        -not $o -or $o.LastWriteTime -lt $_.LastWriteTime -or $o.LastWriteTime -lt $hdr
    }
    $root = $PSScriptRoot
    $bad = $todo | ForEach-Object -ThrottleLimit 6 -Parallel {
        Set-Location $using:root
        $f = $using:flags
        $out = & "$using:llvm\clang++.exe" @f -c $_.FullName -o "build\ps4\obj\$($_.BaseName).o" 2>&1 | Out-String
        if ($LASTEXITCODE) { "== $($_.Name)`n$out" }
    }
    if ($bad) { $bad; throw 'Compilation PS4 échouée.' }

    $link = @('-m', 'elf_x86_64', '-pie', '--script', "$w/link.x", '--eh-frame-hdr', '-o', 'build/ps4/arasaka.elf', "$w/lib/crt1.o") +
        (Get-ChildItem src\*.cpp | ForEach-Object { "build/ps4/obj/$($_.BaseName).o" }) +
        @("-L$w/lib", '-lc', '-lkernel', '-lc++', '-lSDL2', '-lSceUserService', '-lSceVideoOut', '-lSceAudioOut', '-lScePad',
          '-lSceSysmodule', '-lSceNet', '-lSceSsl', '-lSceHttp', '-lSceSystemService', '-lSceCommonDialog', '-lSceWebBrowserDialog')
    Invoke-Tool "$llvm\ld.lld.exe" $link

    $bin = "$oo\bin\windows"; $pkgTool = "$bin\PkgTool.Core.exe"
    Invoke-Tool "$bin\create-fself.exe" @('-in=build/ps4/arasaka.elf', '-out=build/ps4/arasaka.oelf', '--eboot', 'eboot.bin', '--paid', '0x3800000000000011') | Out-Null

    $sfo = 'sce_sys/param.sfo'
    Invoke-Tool $pkgTool @('sfo_new', $sfo) | Out-Null
    foreach ($e in @(
        @('APP_TYPE', 'Integer', '4', '1'), @('APP_VER', 'Utf8', '8', $Version), @('ATTRIBUTE', 'Integer', '4', '0'),
        @('CATEGORY', 'Utf8', '4', 'gd'), @('CONTENT_ID', 'Utf8', '48', $contentId), @('DOWNLOAD_DATA_SIZE', 'Integer', '4', '0'),
        @('SYSTEM_VER', 'Integer', '4', '0'), @('TITLE', 'Utf8', '128', $title), @('TITLE_ID', 'Utf8', '12', $titleId), @('VERSION', 'Utf8', '8', $Version))) {
        Invoke-Tool $pkgTool @('sfo_setentry', $sfo, $e[0], '--type', $e[1], '--maxsize', $e[2], '--value', $e[3]) | Out-Null
    }

    # modules système (libc, libSceFios2) : ceux du projet, sinon ceux de la chaîne d'outils
    if (-not (Test-Path sce_module)) {
        $src = Get-ChildItem $oo -Recurse -Directory -Filter sce_module | Select-Object -First 1
        if (-not $src) { throw 'Dossier sce_module introuvable.' }
        Copy-Item $src.FullName sce_module -Recurse
    }
    $files = @('eboot.bin', 'sce_sys/about/right.sprx', 'sce_sys/param.sfo', 'sce_sys/icon0.png')
    if (Test-Path sce_sys\pic1.png) { $files += 'sce_sys/pic1.png' }
    $files += Get-ChildItem sce_module, assets -Recurse -File | ForEach-Object { $_.FullName.Substring($PSScriptRoot.Length + 1).Replace('\', '/') }
    Invoke-Tool "$bin\create-gp4.exe" @('-out', 'pkg.gp4', "--content-id=$contentId", '--files', ($files -join ' ')) | Out-Null
    Invoke-Tool $pkgTool @('pkg_build', 'pkg.gp4', '.') | Out-Null
    Move-Item "$contentId.pkg" build\ps4\Arasaka.pkg -Force
    Remove-Item eboot.bin, pkg.gp4 -Force
    $p = Get-Item build\ps4\Arasaka.pkg
    "OK $($p.FullName) $([math]::Round($p.Length / 1MB, 1)) Mo"
    # fiche de mise à jour, signée avec la clé privée (hors du projet : sans elle, l'app refuse les mises à jour)
    $key = "$dev\cle-mise-a-jour\arasaka-maj-privee.pem"
    if (-not (Test-Path $key)) { 'Pas de clé de signature : fiche de mise à jour non créée.'; return }
    $pub = "build\ps4\publier"; New-Item -ItemType Directory -Force $pub | Out-Null
    $name = "Arasaka-PS4-v$public"
    Copy-Item $p "$pub\$name.pkg" -Force
    $body = "arasaka-ps4`n$public`n$($p.Length)`n$((Get-FileHash $p -Algorithm SHA256).Hash.ToLower())`n$name.pkg`n"
    $rsa = [Security.Cryptography.RSA]::Create(); $rsa.ImportFromPem([IO.File]::ReadAllText($key))
    $sig = $rsa.SignData([Text.Encoding]::UTF8.GetBytes($body), 'SHA256', [Security.Cryptography.RSASignaturePadding]::Pkcs1)
    [IO.File]::WriteAllText("$PSScriptRoot\$pub\$name.txt", $body + [Convert]::ToHexString($sig).ToLower() + "`n")
    "OK $pub\$name.pkg et .txt"
} finally { Pop-Location }
