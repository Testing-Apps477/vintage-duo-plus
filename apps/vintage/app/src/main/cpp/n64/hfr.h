// The frame rate setting inside OoT HFR, the patch that draws Ocarina of Time at up to 60 fps
// (https://github.com/64-bites/oot-hfr): read and changed in the game's memory while it runs.

#ifndef N64_HFR_H
#define N64_HFR_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

/* The patch's own "Performance" setting. The game itself is the same at each: its logic stays at 20 updates a second. */
enum {
    HFR_NONE = -1,     /* not a game with the patch (or it hasn't started yet) */
    HFR_STANDARD = 0,  /* 20 fps, as the original */
    HFR_ENHANCED = 1,  /* up to 30 */
    HFR_SMOOTHED = 2,  /* up to 60, evenly paced */
    HFR_VARIABLE = 3,  /* up to 60, whatever each moment allows */
};

/**
 * The setting in use. [ram]: RDRAM as the core keeps it, 32-bit words in this CPU's order; [bytes]: its size.
 * The patch is recognised by its code, so each of its versions with that code works, whatever options it was made with.
 */
int hfr_mode(const uint32_t* ram, size_t bytes);

/** Changes the setting at once, as the patch's own Options card does when it closes. False without the patch. */
bool hfr_set_mode(uint32_t* ram, size_t bytes, int mode);

#endif
