# PS1: PCSX ReARMed's libretro core is built by the :psxcore module (libretro.so, from its own jni/Android.mk) and opened
# by core.c with dlopen; so is SwanStation's, by :swancore (libswanstation.so). Builds libvdp_psx.so, and libvdp_disc.so: the library's disc reader (serials), which loads
# beside any console's core.
get_filename_component(PCSX_DIR "${ENGINE_DIR}/pcsx_rearmed" ABSOLUTE)

if(NOT EXISTS "${PCSX_DIR}/frontend/libretro.c")
    message(FATAL_ERROR "PCSX ReARMed source missing at ${PCSX_DIR} (git submodule update --init --recursive)")
endif()

# libretro.h only, from the core's own tree.
set(LIBRETRO_INCLUDE "${PCSX_DIR}/deps/libretro-common/include")

# ---------------------------------------------------------------------------
# libchdr (vendored in PCSX ReARMed, BSD-3-Clause), with its LZMA, zstd and FLAC codecs; zlib is the NDK's.
# disc.c reads .chd discs with it.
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
set_target_properties(chdr PROPERTIES POSITION_INDEPENDENT_CODE ON)
target_link_libraries(chdr z)

add_library(vdp_psx SHARED core.c script.c memwrite.c wide.c achievements.c
    studio_memory.c rewind_buffer.c rewind_jni.c cheat_codes.c cheats_jni.c disc.c fdfile.c ../n64/vulkan.c)

target_include_directories(vdp_psx PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${LIBRETRO_INCLUDE}"
    "${LUA_DIR}/src")

target_link_libraries(vdp_psx lua rcheevos chdr vdp_slang slang_toolchain GLESv3 vulkan android log dl)

add_library(vdp_disc SHARED disc.c fdfile.c)
target_compile_definitions(vdp_disc PRIVATE VDP_DISC_JNI)
target_include_directories(vdp_disc PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}" "${LIBRETRO_INCLUDE}")
target_link_libraries(vdp_disc rcheevos chdr android log)
