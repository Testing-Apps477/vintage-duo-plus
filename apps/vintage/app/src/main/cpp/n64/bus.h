// The emulated machine's memory as the Lua sandbox (script.c) sees it.
//
// The gbaduo_bus_* backend is core.c over the Mupen64Plus-Next libretro core in the app, and a fake RAM in the
// desktop test harness (app/src/test/native). The checked writes on top of it live in
// memwrite.c, shared by both, so the harness tests the same rules the app enforces.

#ifndef GBADUO_BUS_H
#define GBADUO_BUS_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

enum {
    GBADUO_BUS_NONE = 0, // no game loaded
    GBADUO_BUS_GBA = 1,
    GBADUO_BUS_GB = 2,   // GB and GBC
    GBADUO_BUS_SNES = 3, // work RAM at 0x7E0000-0x7FFFFF (first 8 KB mirrored in banks 00-3F/80-BF), cartridge RAM from 0x1000000
    GBADUO_BUS_PSX = 4,  // main RAM (2 MB) at 0x000000-0x1FFFFF, and at 0x80000000 / 0xA0000000 where the CPU sees it
    GBADUO_BUS_N64 = 5,  // RDRAM (8 MB) at 0x80000000 / 0xA0000000 (and physical 0x000000), bytes in the N64's big-endian order;
                         // the cartridge, read-only, at 0xB0000000 (and physical 0x10000000)
};

// ---- backend -----------------------------------------------------------------

/** Which machine is loaded, or GBADUO_BUS_NONE. */
int gbaduo_bus_platform(void);

/** Raw bus reads at any address; 0 when no game is loaded. */
uint8_t gbaduo_bus_read8(uint32_t address);
uint16_t gbaduo_bus_read16(uint32_t address);
uint32_t gbaduo_bus_read32(uint32_t address);

/** Room for a game code and its NUL. */
#define GBADUO_GAME_CODE_SIZE 16

/**
 * The loaded game's code, the same string pack manifests match on: "BPRE" on the GBA, "CGB-BXTJ" / "DMG-????"
 * on the GB, the disc's serial "SLUS-00892" on the PlayStation. Empty when no game is loaded or none is known.
 * [out] holds GBADUO_GAME_CODE_SIZE bytes.
 */
void gbaduo_bus_game_code(char out[GBADUO_GAME_CODE_SIZE]);

/** CRC32 of the whole loaded ROM (what manifests' `crc32` lists), 0 when no game is loaded. */
uint32_t gbaduo_bus_crc32(void);

/** Raw, unchecked byte write. Only memwrite.c calls this. */
void gbaduo_bus_write8(uint32_t address, uint8_t value);

// ---- checked writes (memwrite.c) ------------------------------------------------

/**
 * True when [size] bytes from [address] all lie inside one writable RAM region of
 * [platform]: GBA EWRAM and IWRAM; GB/GBC work RAM and high RAM. ROM, I/O registers,
 * video memory, save memory and everything else are refused.
 */
bool gbaduo_region_writable(int platform, uint32_t address, uint32_t size);

/** Little-endian writes into writable RAM only; false (and nothing written) otherwise. */
bool gbaduo_write8(uint32_t address, uint8_t value);
bool gbaduo_write16(uint32_t address, uint16_t value);
bool gbaduo_write32(uint32_t address, uint32_t value);
bool gbaduo_write_bytes(uint32_t address, const uint8_t* bytes, size_t size);

#endif
