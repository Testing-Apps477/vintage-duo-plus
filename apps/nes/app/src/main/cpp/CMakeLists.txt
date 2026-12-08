cmake_minimum_required(VERSION 3.22.1)
project(gbaduo C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

get_filename_component(FCEUMM_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../engine/fceumm" ABSOLUTE)

if(NOT EXISTS "${FCEUMM_DIR}/src/drivers/libretro/libretro.c")
    message(FATAL_ERROR "FCEUmm source missing at ${FCEUMM_DIR} (git submodule update --init)")
endif()

# ---------------------------------------------------------------------------
# FCEUmm, the NES libretro core (engine/fceumm, a submodule of libretro/libretro-fceumm),
# built as its own shared library the way RetroArch ships its cores. core.c opens it with
# dlopen and drives it through the libretro API. Sources as Makefile.common lists them
# (no NTSC filter, no HD packs), libretro-common's file helpers included: no frontend
# provides them here.
# ---------------------------------------------------------------------------
set(FCEUMM_SRC "${FCEUMM_DIR}/src")
set(FCEUMM_COMMON "${FCEUMM_SRC}/drivers/libretro/libretro-common")
file(GLOB FCEUMM_BOARDS "${FCEUMM_SRC}/boards/*.c")
file(GLOB FCEUMM_INPUT "${FCEUMM_SRC}/input/*.c")
set(FCEUMM_SOURCES ${FCEUMM_BOARDS} ${FCEUMM_INPUT}
    "${FCEUMM_SRC}/drivers/libretro/libretro.c" "${FCEUMM_SRC}/drivers/libretro/libretro_dipswitch.c"
    "${FCEUMM_SRC}/cart.c" "${FCEUMM_SRC}/cheat.c" "${FCEUMM_SRC}/crc32.c" "${FCEUMM_SRC}/fceu-endian.c"
    "${FCEUMM_SRC}/fceu-memory.c" "${FCEUMM_SRC}/fceu.c" "${FCEUMM_SRC}/fds.c" "${FCEUMM_SRC}/fds_apu.c"
    "${FCEUMM_SRC}/file.c" "${FCEUMM_SRC}/filter.c" "${FCEUMM_SRC}/general.c" "${FCEUMM_SRC}/input.c"
    "${FCEUMM_SRC}/md5.c" "${FCEUMM_SRC}/nsf.c" "${FCEUMM_SRC}/palette.c" "${FCEUMM_SRC}/ppu.c"
    "${FCEUMM_SRC}/sound.c" "${FCEUMM_SRC}/state.c" "${FCEUMM_SRC}/video.c" "${FCEUMM_SRC}/vsuni.c"
    "${FCEUMM_SRC}/ines.c" "${FCEUMM_SRC}/unif.c" "${FCEUMM_SRC}/x6502.c"
    "${FCEUMM_COMMON}/compat/compat_posix_string.c" "${FCEUMM_COMMON}/compat/compat_snprintf.c"
    "${FCEUMM_COMMON}/compat/compat_strcasestr.c" "${FCEUMM_COMMON}/compat/compat_strl.c"
    "${FCEUMM_COMMON}/compat/fopen_utf8.c" "${FCEUMM_COMMON}/encodings/encoding_utf.c"
    "${FCEUMM_COMMON}/file/file_path.c" "${FCEUMM_COMMON}/file/file_path_io.c"
    "${FCEUMM_COMMON}/streams/file_stream.c" "${FCEUMM_COMMON}/streams/file_stream_transforms.c"
    "${FCEUMM_COMMON}/string/stdstring.c" "${FCEUMM_COMMON}/time/rtime.c"
    "${FCEUMM_COMMON}/vfs/vfs_implementation.c")

add_library(fceumm_libretro SHARED ${FCEUMM_SOURCES})
target_include_directories(fceumm_libretro PRIVATE
    "${FCEUMM_SRC}/drivers/libretro" "${FCEUMM_COMMON}/include" "${FCEUMM_SRC}" "${FCEUMM_SRC}/input" "${FCEUMM_SRC}/boards")
target_compile_definitions(fceumm_libretro PRIVATE
    __LIBRETRO__ FCEU_VERSION_NUMERIC=9900 FRONTEND_SUPPORTS_RGB565 PSS_STYLE=1)
# The core is the hot loop: optimise it even in debug builds; quiet its own warnings.
target_compile_options(fceumm_libretro PRIVATE -O3 -fno-strict-aliasing -w)
target_link_options(fceumm_libretro PRIVATE "-Wl,--version-script=${FCEUMM_SRC}/drivers/libretro/link.T")
target_link_libraries(fceumm_libretro log m)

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
# (the NES hash is of the ROM itself, iNES header skipped), RAIntegration (Windows) and the libretro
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
    "${FCEUMM_COMMON}/include"
    "${LUA_DIR}/src")

# core.c dlopens the NES core: build and package it with the app.
add_dependencies(gbaduo fceumm_libretro)
target_link_libraries(gbaduo lua rcheevos slang_toolchain GLESv3 android log dl)
