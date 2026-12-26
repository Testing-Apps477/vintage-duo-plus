// What the app needs from PPSSPP beyond the libretro API (see app/src/main/cpp/psp/core.c, which looks these up by
// name). Linked into the libretro core by ../gbaduo.cmake, so PPSSPP's own source stays as it is upstream.
//
// Everything is called on the thread that runs retro_run, between frames.

#include <cstring>
#include <memory>
#include <mutex>
#include <string>

#include <zstd.h>

#include "Common/File/FileUtil.h"
#include "Common/File/Path.h"
#include "Core/Config.h"
#include "Core/CwCheat.h"
#include "Core/ELF/ParamSFO.h"
#include "Core/FileSystems/BlockDevices.h"
#include "Core/Loaders.h"
#include "Core/System.h"

#ifdef _WIN32
#define GBADUO_API extern "C" __declspec(dllexport)
#else
#define GBADUO_API extern "C" __attribute__((visibility("default")))
#endif

namespace Libretro {
extern bool g_pendingBoot;
}

/** 0 while the game is still booting, 1 once it runs, -1 when it couldn't. PPSSPP boots on its own thread, over the first retro_run calls. */
GBADUO_API int retro_gbaduo_boot_state(void) {
	if (Libretro::g_pendingBoot) return 0;
	return PSP_IsInited() ? 1 : -1;
}

/** The running game's DISC_ID ("ULUS10041"), into [out]; empty when it has none (most homebrew). */
GBADUO_API void retro_gbaduo_disc_id(char *out, size_t size) {
	if (!size) return;
	const std::string id = PSP_IsInited() ? g_paramSFO.GetValueString("DISC_ID") : std::string();
	const size_t n = id.size() < size - 1 ? id.size() : size - 1;
	memcpy(out, id.data(), n);
	out[n] = '\0';
}

/**
 * Replaces every cheat with [lines]: for each one "_C1 name" and its code lines ("_L 0x20123456 0x0000270F"), every line
 * ending in a newline; "" for none. (retro_cheat_set reads and writes the whole cheat file again for each cheat.)
 */
GBADUO_API void retro_gbaduo_set_cheats(const char *lines) {
	if (!PSP_IsInited()) return;
	CWCheatEngine engine(g_paramSFO.GetDiscID());
	engine.CreateCheatFile();
	const std::string text = "_S " + g_paramSFO.GetDiscID() + "\n" + lines;
	if (!File::WriteDataToFile(false, text.data(), text.size(), engine.CheatFilename())) return;
	g_Config.bReloadCheats = true;
}

struct GbaduoDisc {
	std::unique_ptr<FileLoader> loader;
	std::unique_ptr<BlockDevice> device;
};

/** Opens the disc image at [path] (.iso, .cso, .chd) for retro_gbaduo_disc_read; NULL when it isn't one. */
GBADUO_API void *retro_gbaduo_disc_open(const char *path) {
	auto disc = std::make_unique<GbaduoDisc>();
	disc->loader.reset(ConstructFileLoader(Path(std::string(path))));
	if (!disc->loader || !disc->loader->Exists()) return nullptr;
	std::string error;
	disc->device.reset(ConstructBlockDevice(disc->loader.get(), &error));
	if (!disc->device || !disc->device->IsOK()) return nullptr;
	return disc.release();
}

/** One 2048-byte sector into [out]; 0 past the end or on a read error. */
GBADUO_API int retro_gbaduo_disc_read(void *handle, uint32_t sector, void *out) {
	auto *disc = static_cast<GbaduoDisc *>(handle);
	if (!disc || sector >= disc->device->GetNumBlocks()) return 0;
	return disc->device->ReadBlock((int)sector, static_cast<u8 *>(out), true) ? 1 : 0;
}

GBADUO_API void retro_gbaduo_disc_close(void *handle) {
	auto *disc = static_cast<GbaduoDisc *>(handle);
	if (!disc) return;
	disc->device.reset();
	delete disc;
}

// A save state is the PSP's whole memory, 40 MB and more: the app keeps them packed with the zstd PPSSPP brings.

/** The most bytes [size] bytes can pack into. */
GBADUO_API size_t retro_gbaduo_pack_bound(size_t size) {
	return ZSTD_compressBound(size);
}

/** Packs [size] bytes into [out]; the packed size, or 0 on failure. */
GBADUO_API size_t retro_gbaduo_pack(void *out, size_t capacity, const void *in, size_t size) {
	const size_t n = ZSTD_compress(out, capacity, in, size, 1);
	return ZSTD_isError(n) ? 0 : n;
}

/** Unpacks into [out], which has room for [capacity] bytes; the unpacked size, or 0 on failure. */
GBADUO_API size_t retro_gbaduo_unpack(void *out, size_t capacity, const void *in, size_t size) {
	const size_t n = ZSTD_decompress(out, capacity, in, size);
	return ZSTD_isError(n) ? 0 : n;
}
