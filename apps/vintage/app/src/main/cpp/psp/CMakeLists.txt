# PSP: PPSSPP's libretro core is built by the :pspcore module (libppsspp_libretro.so, from engine/ppsspp and pspcore/shim)
# and opened by core.c with dlopen. Builds libvdp_psp.so. libretro.h only comes from the core's own tree.
get_filename_component(PPSSPP_DIR "${ENGINE_DIR}/ppsspp" ABSOLUTE)

if(NOT EXISTS "${PPSSPP_DIR}/libretro/libretro-common/include/libretro.h")
    message(FATAL_ERROR "PPSSPP source missing at ${PPSSPP_DIR}: see \"PSP\" in README-PLUS.md for the submodule commands")
endif()

add_library(vdp_psp SHARED core.c script.c memwrite.c wide.c achievements.c
    studio_memory.c rewind_buffer.c rewind_jni.c cheat_codes.c cheats_jni.c disc.c fdfile.c)

target_include_directories(vdp_psp PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${PPSSPP_DIR}/libretro/libretro-common/include"
    "${LUA_DIR}/src")

target_link_libraries(vdp_psp lua rcheevos vdp_slang slang_toolchain GLESv3 EGL android log dl)
