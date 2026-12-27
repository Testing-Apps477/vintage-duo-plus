#pragma once

// N64 widescreen without stretched text. A widescreen code makes a game squeeze a wider 3D view into its 4:3 picture, which
// the app then shows at 16:9. What the game draws flat on top (hearts, text, menus) knows nothing of that and would come out
// too wide, so while this is on the renderers draw it at 3/4 of its width, around the middle of the picture.

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/* Set by the app between frames; off unless it does. */
extern int gbaduo_wide_2d;
/* How many display lists GLideN64 has started, to tell one picture from the next. */
extern unsigned gbaduo_wide_2d_list;

#define GBADUO_WIDE_2D_SCALE 0.75f

#ifdef __cplusplus
}

namespace Wide2D
{
// ParaLLEl-RDP's side: every command for the RDP goes through command(), which passes it on, changed where it draws flat.
struct Machine
{
	const uint8_t *rdram;
	uint32_t rdramSize;
	const uint8_t *dmem;     // the RSP's
	uint32_t viWidth;
	bool upscaled;           // drawing at more than the N64's own resolution
};
struct Output
{
	virtual void enqueue(unsigned words, const uint32_t *command) = 0;
	// Whether texture rectangles stay at the N64's own resolution.
	virtual void nativeRects(bool on) = 0;
	virtual ~Output() {}
};
// A new RDP, with nothing set.
void reset();
void command(const Machine &machine, unsigned words, const uint32_t *command, Output &out);
}
#endif
