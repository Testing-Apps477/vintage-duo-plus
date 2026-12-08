# DS: melonDS linked into libvdp_nds.so, driven by ds_core.cpp.
# ---------------------------------------------------------------------------
# melonDS (engine/melonDS: the Android port, rafaelvcaetano/melonDS-android-lib, GPL-3.0), with its OpenGL ES 3.2
# renderer and the ARM64 JIT. Its core library is linked into this one; ds_core.cpp is its frontend.
# ---------------------------------------------------------------------------
get_filename_component(MELONDS_DIR "${ENGINE_DIR}/melonDS" ABSOLUTE)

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

add_library(vdp_nds SHARED ds_core.cpp script.c memwrite.c wide.c achievements.c
    studio_memory.c rewind_buffer.c rewind_jni.c cheat_codes.c cheats_jni.c)

target_include_directories(vdp_nds PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${LUA_DIR}/src")

target_link_libraries(vdp_nds core lua rcheevos vdp_slang slang_toolchain GLESv3 EGL z android log dl)
