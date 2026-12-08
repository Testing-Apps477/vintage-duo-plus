cmake_minimum_required(VERSION 3.22.1)
project(gbaduo C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

get_filename_component(PCSX_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../engine/pcsx_rearmed" ABSOLUTE)

if(NOT EXISTS "${PCSX_DIR}/frontend/libretro.c")
    message(FATAL_ERROR "PCSX ReARMed source missing at ${PCSX_DIR} (git submodule update --init --recursive)")
endif()

# The core itself, libretro.so, is built by the :psxcore module from PCSX ReARMed's own jni/Android.mk
# and packaged with the app; core.c opens it with dlopen. This file only borrows libretro.h from it,
# and libchdr (below), which disc.c reads .chd discs with for RetroAchievements.
set(LIBRETRO_INCLUDE "${PCSX_DIR}/deps/libretro-common/include")

# ---------------------------------------------------------------------------
# libchdr (vendored in PCSX ReARMed, BSD-3-Clause), with its LZMA, zstd and FLAC codecs; zlib is the NDK's.
# ---------------------------------------------------------------------------
set(LCHDR "${PCSX_DIR}/deps/libchdr")
file(GLOB LCHDR_LZMA "${LCHDR}/deps/lzma-*")
file(GLOB LCHDR_ZSTD "${LCHDR}/deps/zstd-*")
add_library(chdr STATIC
    "${LCHDR}/src/libchdr_bitstream.c" "${LCHDR}/src/libchdr_cdrom.c" "${LCHDR}/src/libchdr_chd.c"
    "${LCHDR}/src/libchdr_codec_cdfl.c" "${LCHDR}/src/libchdr_codec_cdlz.c" "${LCHDR}/src/libchdr_codec_cdzl.c"
    "${LCHDR}/src/libchdr_codec_cdzs.c" "${LCHDR}/src/libchdr_codec_flac.c" "${LCHDR}/src/libchdr_codec_huff.c"
    "${LCHDR}/src/libchdr_codec_lzma.c" "${LCHDR}/src/libchdr_codec_zlib.c" "${LCHDR}/src/libchdr_codec_zstd.c"
    "${LCHDR}/src/libchdr_flac.c" "${LCHDR}/src/libchdr_huffman.c"
    "${LCHDR_LZMA}/src/LzmaDec.c" "${LCHDR_ZSTD}/zstddeclib.c")
target_include_directories(chdr PUBLIC "${LCHDR}/include" PRIVATE "${LCHDR_LZMA}/include" "${LCHDR_ZSTD}")
target_compile_definitions(chdr PRIVATE CHDR_SYSTEM_ZLIB Z7_ST _7ZIP_ST)
target_compile_options(chdr PRIVATE -O2 -w)
target_link_libraries(chdr z)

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
# rc_client + rapi + rhash for discs. Left out: encrypted / zip hashing
# (GBA and GB/GBC hash the ROM itself), RAIntegration (Windows) and the libretro
# helpers. rcheevos makes no network calls itself: achievements.c hands them to Kotlin.
# PlayStation discs are hashed through disc.c's CD reader (rhash/cdreader.c and hash_disc.c).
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
    "${RCHEEVOS_DIR}/src/rhash/hash_disc.c"
    "${RCHEEVOS_DIR}/src/rhash/cdreader.c"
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
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../plus/src/main/cpp/cheats_jni.c"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../plus/src/main/cpp/disc.c"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../plus/src/main/cpp/fdfile.c")

target_include_directories(gbaduo PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../plus/src/main/cpp"
    "${LIBRETRO_INCLUDE}"
    "${LUA_DIR}/src")

target_link_libraries(gbaduo lua rcheevos chdr slang_toolchain GLESv3 android log dl)
