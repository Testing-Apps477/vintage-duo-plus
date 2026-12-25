// A 30 or 60 fps cheat for the normal, unpatched Ocarina of Time (USA 1.0): changed in the game's memory while it runs,
// and all of it put back when it goes off.
//
// The game takes one step per picture, and tells its moving things how long a step is. With shorter steps walking and
// animations keep their speed, but whatever counts steps runs fast. Falling is corrected here. For the rest that would
// get in the way (cutscenes, countdowns, bosses, swimming, bombs...) the game goes back to its 20 fps until it is over.

#ifndef N64_OCARINA_FPS_H
#define N64_OCARINA_FPS_H

#include <stddef.h>
#include <stdint.h>

enum { OCARINA_NONE = -1 }; /* another game, or this one hasn't started yet */

/** Tells the core that the code at [address] changed, so it stops running the old one. */
typedef void (*ocarina_code_changed)(uint32_t address, uint32_t bytes);

/**
 * Keeps the game at [fps]: 30, 60, or anything else for the original. Call it between frames, every frame.
 * [ram]: RDRAM as the core keeps it, 32-bit words in this CPU's order; [bytes]: its size.
 * Returns what the game draws at now: 30, 60, 20 (off, or a moment that needs it) or OCARINA_NONE.
 * It remembers nothing outside [ram], so save states and rewind need no care.
 */
int ocarina_fps(uint32_t* ram, size_t bytes, int fps, ocarina_code_changed changed);

#endif
