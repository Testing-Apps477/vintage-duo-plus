# N64: Mupen64Plus-Next's libretro core is built by the :n64core module (libmupen64plus_next.so, from n64core/jni)
# and opened by core.c with dlopen. Builds libvdp_n64.so.
get_filename_component(M64P_DIR "${ENGINE_DIR}/mupen64plus" ABSOLUTE)

if(NOT EXISTS "${M64P_DIR}/libretro/libretro.c")
    message(FATAL_ERROR "Mupen64Plus-Next source missing at ${M64P_DIR} (git submodule update --init --recursive)")
endif()

# libretro.h only, from the core's own tree.
set(LIBRETRO_INCLUDE "${M64P_DIR}/libretro-common/include")

add_library(vdp_n64 SHARED core.c script.c art.c memwrite.c wide.c achievements.c
    studio_memory.c rewind_buffer.c rewind_jni.c cheat_codes.c cheats_jni.c vulkan.c hfr.c hfr_jni.c ocarina_fps.c
    widescreen.c widescreen_jni.c)

target_include_directories(vdp_n64 PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${LIBRETRO_INCLUDE}"
    "${LUA_DIR}/src")

target_link_libraries(vdp_n64 lua rcheevos vdp_slang slang_toolchain GLESv3 EGL vulkan z android log dl)
