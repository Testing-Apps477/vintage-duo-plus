// Widescreen codes: GameShark lines that make a game draw a wider view, squeezed into its usual picture, which is then
// shown at 16:9. Unlike the core's own cheats they come off cleanly at any moment, whenever they went on: what a line
// overwrites is looked at every frame, so a part of the game that is loaded later, over the line, is known too.

#ifndef N64_WIDESCREEN_H
#define N64_WIDESCREEN_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

/** Tells the core that the code at [address] changed, so it stops running the old one. */
typedef void (*widescreen_changed)(uint32_t address, uint32_t bytes);

/**
 * The game's codes: [count] lines, each an address and a value ("8113F836 3FE3"): 80 and 81 write a byte or two, D0 and D1
 * let the next line work only while the memory has that value. False, and no codes, when there is another kind among them.
 */
bool widescreen_set(const uint32_t* lines, size_t count);

/**
 * Puts the codes in ([on]) or takes them out. Between frames, every frame. [ram]: RDRAM as the core keeps it, 32-bit words
 * in this CPU's order; [bytes]: its size.
 */
void widescreen_service(uint32_t* ram, size_t bytes, bool on, widescreen_changed changed);

/** Takes them out of a copy of the memory, a save state's: a state never has them, so it loads right with them on or off. */
void widescreen_clean(void* ram, size_t bytes);

#endif
