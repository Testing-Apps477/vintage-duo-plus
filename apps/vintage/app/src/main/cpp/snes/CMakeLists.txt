# SNES: its libretro core as its own shared library (libsnes9x_libretro.so), opened by core.c. Builds libvdp_snes.so.
get_filename_component(SNES9X_DIR "${ENGINE_DIR}/snes9x" ABSOLUTE)

if(NOT EXISTS "${SNES9X_DIR}/libretro/libretro.cpp")
    message(FATAL_ERROR "snes9x source missing at ${SNES9X_DIR} (git submodule update --init)")
endif()

# ---------------------------------------------------------------------------
# snes9x, the libretro core (engine/snes9x, a submodule of libretro/snes9x), built
# as its own shared library the way RetroArch ships its cores. core.c opens it with
# dlopen and drives it through the libretro API. Sources as libretro/Makefile.common
# lists them (its libretro-common VFS part included: no frontend provides it here), but gfx.cpp through wide_gfx.cpp,
# which adds Wide view to it.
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
    "${SNES9X_DIR}/crosshairs.cpp" "${SNES9X_DIR}/dma.cpp" "${CMAKE_CURRENT_SOURCE_DIR}/wide_gfx.cpp"
    "${CMAKE_CURRENT_SOURCE_DIR}/wide_games.cpp" "${SNES9X_DIR}/globals.cpp"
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

add_library(vdp_snes SHARED core.c script.c memwrite.c wide.c achievements.c
    studio_memory.c rewind_buffer.c rewind_jni.c cheat_codes.c cheats_jni.c)

target_include_directories(vdp_snes PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${SNES9X_DIR}/libretro"
    "${LUA_DIR}/src")

add_dependencies(vdp_snes snes9x_libretro)
target_link_libraries(vdp_snes lua rcheevos vdp_slang slang_toolchain GLESv3 android log dl)
