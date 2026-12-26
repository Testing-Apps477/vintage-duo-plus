// What core.c (the libretro frontend around PPSSPP) offers the rest of the native code:
// rewind, cheats and RetroAchievements use these instead of reaching into the core.
// All of it runs on the emu thread, between frames.

#ifndef GBADUO_CORE_API_H
#define GBADUO_CORE_API_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

/* The PSP's screen; the frame itself is drawn bigger. */
#define GBADUO_FRAME_W 480
#define GBADUO_FRAME_H 272

/* NativeCore.runFrame's key bits (GbaKeys in NativeCore.kt). */
#define GBADUO_KEY_A      (1u << 0)
#define GBADUO_KEY_B      (1u << 1)
#define GBADUO_KEY_SELECT (1u << 2)
#define GBADUO_KEY_START  (1u << 3)
#define GBADUO_KEY_RIGHT  (1u << 4)
#define GBADUO_KEY_LEFT   (1u << 5)
#define GBADUO_KEY_UP     (1u << 6)
#define GBADUO_KEY_DOWN   (1u << 7)
#define GBADUO_KEY_R      (1u << 8)
#define GBADUO_KEY_L      (1u << 9)
#define GBADUO_KEY_X      (1u << 10)
#define GBADUO_KEY_Y      (1u << 11)
#define GBADUO_KEY_L2     (1u << 12)
#define GBADUO_KEY_R2     (1u << 13)
#define GBADUO_KEY_L3     (1u << 14)
#define GBADUO_KEY_R3     (1u << 15)

/** Whether a game is running. */
bool gbaduo_core_loaded(void);

/** Always NULL: a disc isn't held in memory. */
const void* gbaduo_rom(size_t* size);

/** The game's file; NULL when no game is loaded. */
const char* gbaduo_game_path(void);

/** The PSP's main memory from 0x08000000 and its size in bytes; NULL without a game. */
void* gbaduo_ram(size_t* size);

/** A save state's size in bytes; 0 without a game. */
size_t gbaduo_state_size(void);

/** The machine's state into / from [buffer] ([size] bytes, at least gbaduo_state_size()). */
bool gbaduo_state_save(void* buffer, size_t size);
bool gbaduo_state_load(const void* buffer, size_t size);

/** Replaces every cheat: for each, a "_C1 name" line and its CWCheat lines ("_L 0x20123456 0x0000270F"); "" for none. */
void gbaduo_set_cheats(const char* lines);

/** The game's disc as 2048-byte sectors, whatever its format (.iso, .cso, .chd); NULL when [path] isn't one. */
void* gbaduo_disc_open(const char* path);
bool gbaduo_disc_read(void* disc, uint32_t sector, void* out);
void gbaduo_disc_close(void* disc);

#endif
