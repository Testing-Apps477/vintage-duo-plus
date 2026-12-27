#!/bin/bash
# Builds the emulator cores that the consoles' libraries open by name (the ones with build systems of their own):
#   cores.sh linux|windows BUILD_FOLDER [psx swan n64 psp]
# The libraries end up in BUILD_FOLDER/lib, beside the ones CMakeLists.txt builds. The sources are copied into the build
# folder first, as those builds write beside them.
set -euo pipefail
target=$1
mkdir -p "$2/lib"
build=$(cd "$2" && pwd)
shift 2
here=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
vintage=$(cd "$here/../../vintage" && pwd)
jobs=$(nproc)
wanted=" ${*:-psx swan n64 psp} "

if [ "$target" = windows ]; then
    export CC=x86_64-w64-mingw32-gcc-posix CXX=x86_64-w64-mingw32-g++-posix AR=x86_64-w64-mingw32-ar
    ext=dll
    static="-static -static-libgcc -static-libstdc++"
    toolchain=(-DCMAKE_TOOLCHAIN_FILE="$here/mingw-w64.cmake")
else
    ext=so
    static=
    toolchain=()
fi

copy() { rsync -a --exclude .git "$1/" "$build/$2/"; }

# PS1: PCSX ReARMed.
psx() {
    copy "$vintage/engine/pcsx_rearmed" pcsx
    cd "$build/pcsx"
    local platform=unix
    [ "$target" = windows ] && platform=win64
    make -f Makefile.libretro -j"$jobs" platform=$platform ARCH=x86_64 CC="${CC:-gcc}" CXX="${CXX:-g++}" SHARED="-shared $static"
    cp pcsx_rearmed_libretro.$ext "$build/lib/libretro.$ext"
}

# PS1: SwanStation, with HD textures (see swancore).
swan() {
    cmake -G Ninja -S "$vintage/swancore" -B "$build/swan" -DCMAKE_BUILD_TYPE=Release "${toolchain[@]}" \
        -DCMAKE_SHARED_LINKER_FLAGS="$static"
    cmake --build "$build/swan" --target swanstation_libretro
    find "$build/swan" -name "*swanstation*.$ext" -exec cp {} "$build/lib/libswanstation.$ext" \;
}

# N64: Mupen64Plus-Next, with the app's changes (see n64core/jni).
n64() {
    copy "$vintage/engine/mupen64plus" n64
    cd "$build/n64"
    cp "$vintage"/n64core/jni/gliden64/*.{cpp,h} GLideN64/src/
    cp "$vintage"/n64core/jni/wide/* mupen64plus-video-paraLLEl/
    cp "$vintage/n64core/jni/cheats/CheatUndo.c" mupen64plus-core/src/main/
    cp "$vintage/n64core/jni/cheats/SaveOnly.c" mupen64plus-core/src/main/
    grep -q FrameCamera Makefile.common || cat >> Makefile.common <<'M'

SOURCES_CXX += $(VIDEODIR_GLIDEN64)/src/FrameCamera.cpp $(ROOT_DIR)/mupen64plus-video-paraLLEl/Wide2D.cpp
INCFLAGS += -I$(ROOT_DIR)/mupen64plus-video-paraLLEl
SOURCES_C += $(CORE_DIR)/src/main/CheatUndo.c $(CORE_DIR)/src/main/SaveOnly.c
LDFLAGS += -Wl,--wrap=savestates_save
M
    local options=(platform=unix HAVE_PARALLEL_RSP=1 HAVE_PARALLEL_RDP=1 LLE=1)
    [ "$target" = windows ] && options=(platform=win MSYSTEM=MINGW64 STRINGS=x86_64-w64-mingw32-strings)
    make -j"$jobs" "${options[@]}" ARCH=x86_64 CC="${CC:-gcc}" CXX="${CXX:-g++} ${static%% *}" CC_AS="${CC:-gcc}" GIT_VERSION='" app"'
    cp mupen64plus_next_libretro.$ext "$build/lib/libmupen64plus_next.$ext"
}

# PSP: PPSSPP (see pspcore).
psp() {
    copy "$vintage/engine/ppsspp" ppsspp
    # Making the .rc file's version takes a Windows script.
    sed -i '/set(WIN_VERSION_CMD COMMAND/d' "$build/ppsspp/Core/CMakeLists.txt"
    if [ "$target" = windows ]; then
        # Its sources name Windows' headers as Windows doesn't mind them named; Linux does.
        local cased="$build/headers" name
        mkdir -p "$cased"
        for name in D3Dcommon D3Dcompiler InitGuid ShlObj Uxtheme Vssym32 WS2tcpip Wbemidl WinError WinSock2 WinUser Windows WindowsX Windowsx Winsock2 XInput; do
            echo "#include_next <$(echo $name | tr A-Z a-z).h>" > "$cased/$name.h"
        done
        ln -sf "$($CC -print-file-name=libversion.a)" "$cased/libVersion.a"
        static+=" -L$cased"
        toolchain+=(-DZLIB_LIBRARY="$($CC -print-file-name=libz.a)" -DZLIB_LIBRARY_RELEASE="$($CC -print-file-name=libz.a)")
        toolchain+=(-DCMAKE_C_FLAGS="-I$cased" -DCMAKE_CXX_FLAGS="-I$cased -DTCP_MAXSEG=4") # mingw lacks that one
    fi
    cmake -G Ninja -S "$build/ppsspp" -B "$build/psp" -DCMAKE_BUILD_TYPE=Release "${toolchain[@]}" \
        -DLIBRETRO=ON -DUSE_DISCORD=OFF -DUSE_MINIUPNPC=OFF -DCMAKE_SHARED_LINKER_FLAGS="$static" \
        -DCMAKE_PROJECT_PPSSPP_INCLUDE="$here/ppsspp.cmake" "${PSP_OPTIONS[@]}"
    cmake --build "$build/psp" --target ppsspp_libretro -- -k 0
    find "$build/psp" -name "libppsspp_libretro.*" -exec cp {} "$build/lib/libppsspp_libretro.$ext" \;
}
PSP_OPTIONS=()

for core in psx swan n64 psp; do
    case "$wanted" in *" $core "*) ( $core ) ;; esac
done
