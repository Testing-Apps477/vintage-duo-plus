cmake_minimum_required(VERSION 3.22.1)
project(gbaduo C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# ---------------------------------------------------------------------------
# melonDS (engine/melonDS: the Android port, rafaelvcaetano/melonDS-android-lib, GPL-3.0), with its OpenGL ES 3.2
# renderer and the ARM64 JIT. Its core library is linked into this one; core.cpp is its frontend.
# ---------------------------------------------------------------------------
get_filename_component(MELONDS_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../engine/melonDS" ABSOLUTE)

if(NOT EXISTS "${MELONDS_DIR}/src/NDS.cpp")
    message(FATAL_ERROR "melonDS source missing at ${MELONDS_DIR} (git submodule update --init --recursive)")
endif()

set(BUILD_QT_SDL OFF CACHE BOOL "" FORCE)
set(ENABLE_GDBSTUB OFF CACHE BOOL "" FORCE)
set(ENABLE_JIT ON CACHE BOOL "" FORCE)
set(ENABLE_OGLRENDERER ON CACHE BOOL "" FORCE)
set(ENABLE_LTO_RELEASE OFF CACHE BOOL "" FORCE)
set(ENABLE_LTO OFF CACHE BOOL "" FORCE)
# OpenGL ES 3.2 from the NDK, not the desktop loader melonDS uses by default.
add_compile_definitions("MELONDS_GL_HEADER=<GLES3/gl32.h>")
add_subdirectory("${MELONDS_DIR}" melonds EXCLUDE_FROM_ALL)
# The emulator is the hot loop: optimised in debug builds too.
target_compile_options(core PRIVATE -O2)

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
# rc_client + rapi + rhash for cartridge ROMs (the DS hash reads the ROM file). Left out: discs,
# encrypted / zip hashing, RAIntegration (Windows) and the libretro helpers. rcheevos makes no
# network calls itself: achievements.c hands them to Kotlin.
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

add_library(gbaduo SHARED script.c memwrite.c wide.c achievements.c
    slang_source.cpp slang_preset.cpp slang_translate.cpp slang_chain_plan.cpp slang_chain.cpp slang_jni.cpp)

target_sources(gbaduo PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/../../../../plus/src/main/cpp/studio_memory.c")
target_sources(gbaduo PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../plus/src/main/cpp/rewind_buffer.c"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../plus/src/main/cpp/rewind_jni.c"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../plus/src/main/cpp/cheat_codes.c"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../plus/src/main/cpp/cheats_jni.c"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../plus/src/main/cpp/ds_core.cpp")

target_include_directories(gbaduo PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../plus/src/main/cpp"
    "${LUA_DIR}/src")

target_link_libraries(gbaduo core lua rcheevos slang_toolchain GLESv3 EGL z android log dl)
