// What core.c (the libretro frontend around Mupen64Plus-Next) offers the rest of the native code:
// rewind, cheats and RetroAchievements use these instead of reaching into the core.
// All of it runs on the emu thread, between frames.

#ifndef GBADUO_CORE_API_H
#define GBADUO_CORE_API_H

#include <stdint.h>
#include <stdbool.h>
#include <stddef.h>

/* The game's picture as the app lays it out, in pixels (a 4:3 TV picture); the frame itself is drawn bigger. */
#define GBADUO_FRAME_W 320
#define GBADUO_FRAME_H 240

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

/** The cartridge's bytes as its file has them (any byte order); NULL without a game. */
const void* gbaduo_rom(size_t* size);

/** The cartridge file the game was loaded from; NULL when no game is loaded. */
const char* gbaduo_game_path(void);

/** RDRAM as the core keeps it (32-bit words in this CPU's order) and its size in bytes; NULL without a game. */
void* gbaduo_ram(size_t* size);

/** A save state's size in bytes; 0 without a game. */
size_t gbaduo_state_size(void);

/** The machine's state into / from [buffer] ([size] bytes, at least gbaduo_state_size()). */
bool gbaduo_state_save(void* buffer, size_t size);
bool gbaduo_state_load(const void* buffer, size_t size);

/** Removes every cheat. */
void gbaduo_cheats_reset(void);

/** Adds cheat [index]: [code] is one RetroArch .cht code (GameShark lines "XXXXXXXX YYYY", joined by '+'). */
void gbaduo_cheat_set(unsigned index, bool enabled, const char* code);

/** Turns cheat [index] off and puts back what its codes had overwritten; removing it alone leaves its values in the game. */
void gbaduo_cheat_undo(unsigned index);

/** Whether [gbaduo_code_changed] works: a core built without it must not have its game's code changed. */
bool gbaduo_can_change_code(void);

/** After changing the game's own code in [gbaduo_ram]: the core drops what it had compiled from it. Between frames only. */
void gbaduo_code_changed(uint32_t address, uint32_t bytes);

/** The console's start-up code is running. It checks the game's code, and stops for good if that was changed. */
bool gbaduo_starting(void);

/** Draws what the game draws flat (hearts, text, menus) narrower, to look right in a picture shown at 16:9. Between frames only. */
void gbaduo_wide_2d(bool on);

#endif
