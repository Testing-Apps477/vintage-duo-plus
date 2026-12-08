cmake_minimum_required(VERSION 3.22.1)
project(gbaduo C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

get_filename_component(SNES9X_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../engine/snes9x" ABSOLUTE)

if(NOT EXISTS "${SNES9X_DIR}/libretro/libretro.cpp")
    message(FATAL_ERROR "snes9x source missing at ${SNES9X_DIR} (git submodule update --init)")
endif()

# ---------------------------------------------------------------------------
# snes9x, the libretro core (engine/snes9x, a submodule of libretro/snes9x), built
# as its own shared library the way RetroArch ships its cores. core.c opens it with
# dlopen and drives it through the libretro API. Sources as libretro/Makefile.common
# lists them (its libretro-common VFS part included: no frontend provides it here).
# ---------------------------------------------------------------------------
set(SNES9X_COMMON "${SNES9X_DIR}/libretro/libretro-common")
set(SNES9X_SOURCES
    "${SNES9X_DIR}/c4emu.c" "${SNES9X_DIR}/msu1.c" "${SNES9X_DIR}/zipfile.c" "${SNES9X_DIR}/srtc.c"
    "${SNES9X_DIR}/obc1.c" "${SNES9X_DIR}/bsflash.c" "${SNES9X_DIR}/tile.c" "${SNES9X_DIR}/bsx.c"
    "${SNES9X_DIR}/spc7110.c" "${SNES9X_DIR}/fxemu.c" "${SNES9X_DIR}/sdd1.c" "${SNES9X_DIR}/seta.c"
    "${SNES9X_DIR}/sa1hw.c" "${SNES9X_DIR}/dsp.c" "${SNES9X_DIR}/filter/snes_ntsc.c"
    "${SNES9X_DIR}/apu/apu.cpp" "${SNES9X_DIR}/apu/bapu/dsp/sdsp.cpp" "${SNES9X_DIR}/apu/bapu/smp/smp.cpp"
    "${SNES9X_DIR}/apu/bapu/smp/smp_state.cpp" "${SNES9X_DIR}/cheats2.cpp" "${SNES9X_DIR}/clip.cpp"
    "${SNES9X_DIR}/controls.cpp" "${SNES9X_DIR}/cpu.cpp" "${SNES9X_DIR}/cpuexec.cpp" "${SNES9X_DIR}/cpuops.cpp"
    "${SNES9X_DIR}/crosshairs.cpp" "${SNES9X_DIR}/dma.cpp" "${SNES9X_DIR}/gfx.cpp" "${SNES9X_DIR}/globals.cpp"
    "${SNES9X_DIR}/loadzip.cpp" "${SNES9X_DIR}/memmap.cpp" "${SNES9X_DIR}/ppu.cpp" "${SNES9X_DIR}/sa1.cpp"
    "${SNES9X_DIR}/sa1cpu.cpp" "${SNES9X_DIR}/snapshot.cpp" "${SNES9X_DIR}/sha256.cpp" "${SNES9X_DIR}/bml.cpp"
    "${SNES9X_DIR}/fscompat.cpp" "${SNES9X_DIR}/libretro/libretro.cpp"
    "${SNES9X_COMMON}/compat/compat_posix_string.c" "${SNES9X_COMMON}/compat/compat_strcasestr.c"
    "${SNES9X_COMMON}/compat/compat_snprintf.c" "${SNES9X_COMMON}/compat/compat_strl.c"
    "${SNES9X_COMMON}/compat/fopen_utf8.c" "${SNES9X_COMMON}/encodings/encoding_utf.c"
    "${SNES9X_COMMON}/encodings/encoding_crc32.c" "${SNES9X_COMMON}/encodings/encoding_deflate.c"
    "${SNES9X_COMMON}/features/features_cpu.c" "${SNES9X_COMMON}/file/file_path.c"
    "${SNES9X_COMMON}/file/file_path_io.c" "${SNES9X_COMMON}/streams/file_stream.c"
    "${SNES9X_COMMON}/streams/file_stream_transforms.c" "${SNES9X_COMMON}/string/rstrtod.c"
    "${SNES9X_COMMON}/string/stdstring.c" "${SNES9X_COMMON}/time/rtime.c"
    "${SNES9X_COMMON}/vfs/vfs_implementation.c" "${SNES9X_COMMON}/vfs/vfs_hybrid.c"
    "${SNES9X_COMMON}/file/retro_dirent.c")

add_library(snes9x_libretro SHARED ${SNES9X_SOURCES})
target_include_directories(snes9x_libretro PRIVATE
    "${SNES9X_DIR}/libretro" "${SNES9X_COMMON}/include" "${SNES9X_DIR}" "${SNES9X_DIR}/apu" "${SNES9X_DIR}/apu/bapu")
target_compile_definitions(snes9x_libretro PRIVATE ANDROID __LIBRETRO__ SKIP_STDIO_REDEFINES ALLOW_CPU_OVERCLOCK)
# The core is the hot loop: optimise it even in debug builds; quiet its own warnings.
target_compile_options(snes9x_libretro PRIVATE -O3 -fno-strict-aliasing -w)
target_link_options(snes9x_libretro PRIVATE "-Wl,--version-script=${SNES9X_DIR}/libretro/link.T")
target_link_libraries(snes9x_libretro log m)

# ---------------------------------------------------------------------------
# Vendored Lua 5.4.7 (plain source tree, not a submodule — see engine/lua).
# Compiled generic/ANSI (no LUA_USE_* define): no dynamic C module loading,
# no OS-specific features. lua.c/luac.c are the standalone CLI tools (each has
# its own main()) and are excluded from the library.
# ---------------------------------------------------------------------------
get_filename_component(LUA_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../engine/lua" ABSOLUTE)

if(NOT EXISTS "${LUA_DIR}/src/lua.h")
    message(FATAL_ERROR "Lua source missing at ${LUA_DIR}")
endif()

file(GLOB LUA_SOURCES "${LUA_DIR}/src/*.c")
list(FILTER LUA_SOURCES EXCLUDE REGEX "/lua\\.c$|/luac\\.c$")

add_library(lua STATIC ${LUA_SOURCES})
target_include_directories(lua PUBLIC "${LUA_DIR}/src")
# lstrlib.c's pattern matcher calls this (script.c) so a pathological pattern can't
# run past the script's time budget (local patch to the vendored source).
target_compile_definitions(lua PRIVATE LUA_PATTERN_STEP_HOOK=gbaduo_pattern_step)

# ---------------------------------------------------------------------------
# Vendored rcheevos 12.5.0 (RetroAchievements runtime, MIT — see engine/rcheevos).
# rc_client + rapi + rhash for ROM files. Left out: disc / encrypted / zip hashing
# (GBA and GB/GBC hash the ROM itself), RAIntegration (Windows) and the libretro
# helpers. rcheevos makes no network calls itself: achievements.c hands them to Kotlin.
# ---------------------------------------------------------------------------
get_filename_component(RCHEEVOS_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../engine/rcheevos" ABSOLUTE)

if(NOT EXISTS "${RCHEEVOS_DIR}/include/rc_client.h")
    message(FATAL_ERROR "rcheevos source missing at ${RCHEEVOS_DIR}")
endif()

file(GLOB RCHEEVOS_SOURCES
    "${RCHEEVOS_DIR}/src/rcheevos/*.c"
    "${RCHEEVOS_DIR}/src/rapi/*.c"
    "${RCHEEVOS_DIR}/src/rhash/hash.c"
    "${RCHEEVOS_DIR}/src/rhash/hash_rom.c"
    "${RCHEEVOS_DIR}/src/rhash/md5.c"
    "${RCHEEVOS_DIR}/src/rc_client.c"
    "${RCHEEVOS_DIR}/src/rc_compat.c"
    "${RCHEEVOS_DIR}/src/rc_util.c"
    "${RCHEEVOS_DIR}/src/rc_version.c")

add_library(rcheevos STATIC ${RCHEEVOS_SOURCES})
target_include_directories(rcheevos PUBLIC "${RCHEEVOS_DIR}/include")
target_compile_definitions(rcheevos PUBLIC
    RC_DISABLE_LUA
    RC_CLIENT_SUPPORTS_HASH
    RC_HASH_NO_DISC
    RC_HASH_NO_ENCRYPTED
    RC_HASH_NO_ZIP)

# glslang + SPIRV-Cross (vendored under engine/) for the libretro slang shader chain.
include("${CMAKE_CURRENT_SOURCE_DIR}/slang_toolchain.cmake")

add_library(gbaduo SHARED core.c script.c memwrite.c wide.c achievements.c
    slang_source.cpp slang_preset.cpp slang_translate.cpp slang_chain_plan.cpp slang_chain.cpp slang_jni.cpp)

target_sources(gbaduo PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/../../../../plus/src/main/cpp/studio_memory.c")
target_sources(gbaduo PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../plus/src/main/cpp/rewind_buffer.c"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../plus/src/main/cpp/rewind_jni.c"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../plus/src/main/cpp/cheat_codes.c"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../plus/src/main/cpp/cheats_jni.c")

target_include_directories(gbaduo PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../plus/src/main/cpp"
    "${SNES9X_DIR}/libretro"
    "${LUA_DIR}/src")

# core.c dlopens the SNES core: build and package it with the app.
add_dependencies(gbaduo snes9x_libretro)
target_link_libraries(gbaduo lua rcheevos slang_toolchain GLESv3 android log dl)
