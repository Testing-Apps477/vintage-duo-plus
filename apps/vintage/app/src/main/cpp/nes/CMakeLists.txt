# NES: its libretro core as its own shared library (libfceumm_libretro.so), opened by core.c. Builds libvdp_nes.so.
get_filename_component(FCEUMM_DIR "${ENGINE_DIR}/fceumm" ABSOLUTE)

if(NOT EXISTS "${FCEUMM_DIR}/src/drivers/libretro/libretro.c")
    message(FATAL_ERROR "FCEUmm source missing at ${FCEUMM_DIR} (git submodule update --init)")
endif()

# ---------------------------------------------------------------------------
# FCEUmm, the NES libretro core (engine/fceumm, a submodule of libretro/libretro-fceumm),
# built as its own shared library the way RetroArch ships its cores. core.c opens it with
# dlopen and drives it through the libretro API. Sources as Makefile.common lists them
# (no NTSC filter, no HD packs), libretro-common's file helpers included: no frontend
# provides them here. ppu.c goes in through wide_ppu.c, which adds Wide view to it.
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
    "${FCEUMM_SRC}/md5.c" "${FCEUMM_SRC}/nsf.c" "${FCEUMM_SRC}/palette.c" "${CMAKE_CURRENT_SOURCE_DIR}/wide_ppu.c"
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

add_library(vdp_nes SHARED core.c script.c memwrite.c wide.c achievements.c
    studio_memory.c rewind_buffer.c rewind_jni.c cheat_codes.c cheats_jni.c)

target_include_directories(vdp_nes PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${FCEUMM_COMMON}/include"
    "${LUA_DIR}/src")

add_dependencies(vdp_nes fceumm_libretro)
target_link_libraries(vdp_nes lua rcheevos vdp_slang slang_toolchain GLESv3 android log dl)
