cmake_minimum_required(VERSION 3.22.1)
project(vintageduo C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# One app, one native library per system (libvdp_gba.so, libvdp_snes.so, ..., libvdp_psp.so).
# Each is built from its own folder; Lua, rcheevos and the shader chain are shared.
get_filename_component(ENGINE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../engine" ABSOLUTE)

# Vendored Lua 5.4.7 (plain source tree, not a submodule — see engine/lua).
# Compiled generic/ANSI (no LUA_USE_* define): no dynamic C module loading,
# no OS-specific features. lua.c/luac.c are the standalone CLI tools (each has
# its own main()) and are excluded from the library.
# ---------------------------------------------------------------------------
get_filename_component(LUA_DIR "${ENGINE_DIR}/lua" ABSOLUTE)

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
# rc_client + rapi + rhash for ROM files and PlayStation discs (read through psx/disc.c's CD reader).
# Left out: encrypted / zip hashing (the ROM itself is hashed), RAIntegration (Windows) and the libretro
# helpers. rcheevos makes no network calls itself: achievements.c hands them to Kotlin.
# ---------------------------------------------------------------------------
get_filename_component(RCHEEVOS_DIR "${ENGINE_DIR}/rcheevos" ABSOLUTE)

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

# The shader chain is the same for every system: built once, linked into each library.
add_library(vdp_slang OBJECT
    common/slang_source.cpp common/slang_preset.cpp common/slang_translate.cpp
    common/slang_chain_plan.cpp common/slang_chain.cpp common/slang_jni.cpp)
set_target_properties(vdp_slang PROPERTIES POSITION_INDEPENDENT_CODE ON)
target_include_directories(vdp_slang PUBLIC "${CMAKE_CURRENT_SOURCE_DIR}/common")
target_link_libraries(vdp_slang PUBLIC slang_toolchain)

set_target_properties(lua rcheevos PROPERTIES POSITION_INDEPENDENT_CODE ON)

add_subdirectory(gba)
add_subdirectory(snes)
add_subdirectory(nes)
add_subdirectory(nds)
add_subdirectory(psx)
add_subdirectory(n64)
add_subdirectory(psp)
