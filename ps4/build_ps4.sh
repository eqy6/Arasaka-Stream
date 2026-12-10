#!/usr/bin/env bash
# Compile l'app pour PS4 et fabrique le .pkg (OpenOrbis + LLVM 18, depuis Git Bash).
set -e
cd "$(dirname "$0")"

# Outils : dossier « ps4-dev » à côté du dossier du projet (ou variable PS4_DEV)
PS4_DEV="${PS4_DEV:-$(cd ../.. && pwd)/ps4-dev}"
OO="$PS4_DEV/OpenOrbis/PS4Toolchain"
LLVM="$PS4_DEV/LLVM/bin"
export OO_PS4_TOOLCHAIN="$(cygpath -w "$OO")"
export DOTNET_ROLL_FORWARD=Major
W="$(cygpath -m "$OO")"

TITLE="Arasaka"
VERSION="1.00"
TITLE_ID="ARSK00001"
CONTENT_ID="IV0000-ARSK00001_00-ARASAKASTREAM000"

OBJ=build/ps4/obj
mkdir -p "$OBJ"

CXXFLAGS="--target=x86_64-pc-freebsd12-elf -fPIC -funwind-tables -fexceptions -fcxx-exceptions -std=gnu++17 -O2 -D__PS4__ \
  -isysroot $W -isystem $W/include -isystem $W/include/c++/v1 -I$W/include/SDL2 -Wno-everything"

objs=()
for f in src/*.cpp; do
  o="$OBJ/$(basename "${f%.cpp}").o"
  if [ ! -f "$o" ] || [ "$f" -nt "$o" ] || [ -n "$(find src -name '*.h' -newer "$o" -print -quit)" ]; then
    echo "  CXX $f"
    "$LLVM/clang++" $CXXFLAGS -c "$f" -o "$o"
  fi
  objs+=("$o")
done

echo "  LD  eboot"
"$LLVM/ld.lld" -m elf_x86_64 -pie --script "$W/link.x" --eh-frame-hdr -o build/ps4/arasaka.elf \
  "$W/lib/crt1.o" "${objs[@]}" -L"$W/lib" \
  -lc -lkernel -lc++ -lSDL2 -lSceUserService -lSceVideoOut -lSceAudioOut -lScePad -lSceSysmodule \
  -lSceNet -lSceSsl -lSceHttp -lSceSystemService -lSceCommonDialog -lSceWebBrowserDialog

B="$OO/bin/windows"
"$B/create-fself.exe" -in=build/ps4/arasaka.elf -out=build/ps4/arasaka.oelf --eboot eboot.bin --paid 0x3800000000000011 >/dev/null

S=sce_sys/param.sfo
P="$B/PkgTool.Core.exe"
"$P" sfo_new $S >/dev/null
set_sfo() { "$P" sfo_setentry $S "$1" --type "$2" --maxsize "$3" --value "$4" >/dev/null; }
set_sfo APP_TYPE Integer 4 1
set_sfo APP_VER Utf8 8 "$VERSION"
set_sfo ATTRIBUTE Integer 4 0
set_sfo CATEGORY Utf8 4 gd
set_sfo CONTENT_ID Utf8 48 "$CONTENT_ID"
set_sfo DOWNLOAD_DATA_SIZE Integer 4 0
set_sfo SYSTEM_VER Integer 4 0
set_sfo TITLE Utf8 128 "$TITLE"
set_sfo TITLE_ID Utf8 12 "$TITLE_ID"
set_sfo VERSION Utf8 8 "$VERSION"

files="eboot.bin sce_sys/about/right.sprx sce_sys/param.sfo sce_sys/icon0.png"
[ -f sce_sys/pic1.png ] && files="$files sce_sys/pic1.png"
for f in sce_module/* assets/fonts/* assets/images/*; do files="$files $f"; done
"$B/create-gp4.exe" -out pkg.gp4 --content-id="$CONTENT_ID" --files "$files" >/dev/null
"$P" pkg_build pkg.gp4 . >/dev/null
mkdir -p build/ps4
mv -f "$CONTENT_ID.pkg" build/ps4/Arasaka.pkg
rm -f eboot.bin pkg.gp4
ls -l build/ps4/Arasaka.pkg
