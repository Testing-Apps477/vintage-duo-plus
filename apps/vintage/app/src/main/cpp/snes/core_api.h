// What core.c (the libretro frontend around snes9x) offers the rest of the native code:
// rewind, cheats and RetroAchievements use these instead of reaching into the core.
// All of it runs on the emu thread, between frames.

#ifndef GBADUO_CORE_API_H
#define GBADUO_CORE_API_H

#include <stdbool.h>
#include <stddef.h>

/* The game's picture as the app lays it out, in pixels. NativeCore.videoBuffer() holds up to twice this on each axis (hi-res, interlaced). */
#define GBADUO_FRAME_W 256
#define GBADUO_FRAME_H 224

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

/** Whether a game is running. */
bool gbaduo_core_loaded(void);

/** The loaded ROM's bytes as the player's file has them (copier header included); NULL when none. */
const void* gbaduo_rom(size_t* size);

/** A save state's size in bytes; 0 without a game. */
size_t gbaduo_state_size(void);

/** The machine's state into / from [buffer] ([size] bytes, at least gbaduo_state_size()). */
bool gbaduo_state_save(void* buffer, size_t size);
bool gbaduo_state_load(const void* buffer, size_t size);

/** Removes every cheat. */
void gbaduo_cheats_reset(void);

/** Adds cheat [index]: [code] is one RetroArch .cht code (Game Genie or Pro Action Replay, parts joined by '+'). */
void gbaduo_cheat_set(unsigned index, bool enabled, const char* code);

#endif
