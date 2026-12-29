#include "Wide2D.h"

#include <algorithm>
#include <string.h>

#ifdef _WIN32
#define EXPORTED __declspec(dllexport)
#else
#define EXPORTED __attribute__((visibility("default")))
#endif

extern "C" {
int gbaduo_wide_2d = 0;
unsigned gbaduo_wide_2d_list = 0;

EXPORTED void retro_gbaduo_wide_2d(int on)
{
	gbaduo_wide_2d = on;
}
}

namespace Wide2D
{
namespace
{
enum : uint32_t
{
	TRIANGLE_FIRST = 0x08, TRIANGLE_LAST = 0x0F, TRIANGLE_SHADE = 4, TRIANGLE_TEXTURE = 2, TRIANGLE_Z = 1,
	TEX_RECT = 0x24, TEX_RECT_FLIP = 0x25, SYNC_PIPE = 0x27, SYNC_FULL = 0x29, SCISSOR = 0x2D, OTHER_MODES = 0x2F,
	FILL_RECT = 0x36, FILL_COLOR = 0x37, COMBINE = 0x3C, TEXTURE_IMAGE = 0x3D, MASK_IMAGE = 0x3E, COLOR_IMAGE = 0x3F
};
enum : uint32_t { CYCLE_COPY = 2, CYCLE_FILL = 3 };

struct Command
{
	uint32_t w0, w1;
	bool operator==(const Command &o) const { return w0 == o.w0 && w1 == o.w1; }
	bool operator!=(const Command &o) const { return !(*this == o); }
};

// What the game set last, and what the RDP has now: they differ while something of ours is in place.
struct State { Command scissor, modes, combine, fill; };
State game, rdp;
bool nativeRects = true;

uint32_t colorAddress, colorWidth, colorSize, zAddress, textureAddress;

// Whether the picture being drawn, and the one before it, has 3D in it.
bool seen3D, had3D;
// A shape closing over the picture (Super Mario 64's star between levels) is being drawn: it has to reach the sides.
bool closing;
bool taskStart = true;
uint32_t pictureAddress = ~0u;
bool wasOn;

// Pictures drawn lately: a texture out of one of them is an effect on the 3D view, as wide as that.
const unsigned KEPT = 16;
struct { uint32_t address, bytes, used; } pictures[KEPT];
uint32_t useCount;

// The scale as a fraction, for whole numbers: 3/4.
int32_t scaled(int64_t value) { return int32_t(value * 3 / 4); }
int32_t steeper(int64_t value) { return int32_t(value * 4 / 3); }
// About the middle of the picture; [one] is a pixel in the units of [x].
int32_t squeezed(int64_t x, int64_t one) { return int32_t((x * 3 + int64_t(colorWidth) * one / 2) >> 2); }

uint32_t cycle(const Command &modes) { return (modes.w0 >> 20) & 3; }

template <int BITS> int32_t sext(uint32_t v) { return int32_t(v << (32 - BITS)) >> (32 - BITS); }

void keepPicture()
{
	unsigned oldest = 0;
	for (unsigned i = 0; i < KEPT; i++)
	{
		if (pictures[i].address == colorAddress && pictures[i].bytes) { oldest = i; break; }
		if (pictures[i].used < pictures[oldest].used) oldest = i;
	}
	pictures[oldest].address = colorAddress;
	pictures[oldest].bytes = colorWidth * (colorWidth * 3 / 4) << colorSize >> 1;
	pictures[oldest].used = ++useCount;
}

bool textureIsPicture()
{
	for (auto &p : pictures)
	{
		if (textureAddress < p.address || textureAddress - p.address >= p.bytes) continue;
		p.used = ++useCount;
		return true;
	}
	return false;
}

// As large as the picture the game shows; not a small texture of its own.
bool wholePicture(const Machine &m)
{
	return colorSize >= 2 && colorWidth >= 256 && (colorWidth == m.viWidth || colorWidth * 2 == m.viWidth);
}

// That picture, or another the game works on, and not its depth buffer.
bool onScreen(const Machine &m) { return colorAddress != zAddress && wholePicture(m); }

// The projection of what the RSP is drawing: flat, or with perspective. SMALL is perspective in a small part of the picture,
// for something that turns among the flat things (Ocarina of Time's A button). Only for the microcodes known to keep it here.
enum Projection { UNKNOWN, FLAT, PERSPECTIVE, SMALL };

// Where a microcode keeps its projection and its viewport.
struct Layout { uint32_t projection, viewport; };
const Layout F3DEX2 = { 0x40, 0xE0 }, FAST3D = { 0x3A0, 0x320 };

const Layout *knownMicrocode(const Machine &m)
{
	static uint32_t last = ~0u, age;
	static const Layout *known;
	uint32_t task[2]; // its type, and where its data is
	memcpy(&task[0], m.dmem + 0xFC0, 4);
	memcpy(&task[1], m.dmem + 0xFC0 + 0x18, 4);
	const uint32_t data = task[1] & 0xFFFFFF;
	if (task[0] != 1 || data + 0x800 > m.rdramSize) return nullptr;
	if (data == last && ++age < 4096) return known;
	last = data;
	age = 0;
	known = nullptr;
	// "RSP Gfx ucode F3DEX       fifo 2.08  Yoshitaka Yasumoto 1999 Nintendo."
	char text[0x800];
	for (uint32_t i = 0; i < sizeof(text); i++) text[i] = char(m.rdram[(data + i) ^ 3]);
	// Super Mario 64 and other early games: "RSP SW Version: 2.0D, 04-01-96".
	static const char early[] = "RSP SW Version: 2.0";
	if (std::search(text, text + sizeof(text), early, early + sizeof(early) - 1) != text + sizeof(text)) return known = &FAST3D;
	static const char name[] = "RSP Gfx ucode F3D";
	auto at = std::search(text, text + sizeof(text), name, name + sizeof(name) - 1);
	if (text + sizeof(text) - at < 40) return nullptr;
	static const char version[] = " 2.";
	return known = std::search(at, at + 40, version, version + 3) != at + 40 ? &F3DEX2 : nullptr;
}

Projection projectionNow(const Machine &m)
{
	const Layout *layout = knownMicrocode(m);
	if (!layout) return UNKNOWN;
	uint32_t matrix[16];
	memcpy(matrix, m.dmem + layout->projection, sizeof(matrix));
	for (int row = 0; row < 4; row++)
	{
		const int32_t w = int32_t((matrix[row * 2 + 1] << 16) | (matrix[row * 2 + 9] & 0xFFFF));
		if (w == (row == 3 ? 0x10000 : 0)) continue;
		// Half the width of the view, in quarters of a pixel.
		uint32_t view;
		memcpy(&view, m.dmem + layout->viewport, 4);
		const int32_t half = int32_t(view) >> 16;
		return half > 0 && half * 5 < int32_t(colorWidth) * 4 ? SMALL : PERSPECTIVE;
	}
	return FLAT;
}

void put(Output &out, uint32_t op, const Command &c, Command &now)
{
	if (now == c) return;
	const uint32_t sync[2] = { SYNC_PIPE << 24, 0 };
	if (op != SCISSOR) out.enqueue(2, sync);
	const uint32_t words[2] = { c.w0, c.w1 };
	out.enqueue(2, words);
	now = c;
}

void setNativeRects(Output &out, bool on)
{
	if (nativeRects != on) out.nativeRects(on);
	nativeRects = on;
}

void restore(Output &out)
{
	put(out, SCISSOR, game.scissor, rdp.scissor);
	put(out, OTHER_MODES, game.modes, rdp.modes);
	put(out, COMBINE, game.combine, rdp.combine);
	put(out, FILL_COLOR, game.fill, rdp.fill);
	setNativeRects(out, true);
}

Command scissor(uint32_t left, uint32_t top, uint32_t right, uint32_t bottom, uint32_t flags)
{
	return { SCISSOR << 24 | left << 12 | top, (flags & 0xFF000000u) | right << 12 | bottom };
}

// The game's own scissor, squeezed with what it cuts: something waiting beside the picture stays out of it.
Command squeezedScissor()
{
	const uint32_t left = (game.scissor.w0 >> 12) & 0xFFF, right = (game.scissor.w1 >> 12) & 0xFFF;
	return scissor(squeezed(left, 4), game.scissor.w0 & 0xFFF, squeezed(right, 4), game.scissor.w1 & 0xFFF, game.scissor.w1);
}

// Black where a squeezed background leaves the picture bare: the game thinks it covers all of it.
void clearSides(Output &out, uint32_t top, uint32_t bottom)
{
	const uint32_t side = colorWidth / 8;
	put(out, OTHER_MODES, { OTHER_MODES << 24 | CYCLE_FILL << 20, 0 }, rdp.modes);
	put(out, FILL_COLOR, { FILL_COLOR << 24, 0x00010001 }, rdp.fill);
	put(out, SCISSOR, scissor(0, 0, colorWidth * 4, 0xFFF, 0), rdp.scissor);
	const uint32_t left[2] = { FILL_RECT << 24 | (side - 1) << 14 | (bottom - 1) << 2, top << 2 };
	const uint32_t right[2] = { FILL_RECT << 24 | (colorWidth - 1) << 14 | (bottom - 1) << 2, (colorWidth - side) << 14 | top << 2 };
	out.enqueue(2, left);
	out.enqueue(2, right);
	restore(out);
}

// Whether it reaches from one side of what may be drawn on to the other; not when that is only a button's place. In quarters
// of a pixel.
bool acrossAll(int32_t left, int32_t right)
{
	const int32_t from = (game.scissor.w0 >> 12) & 0xFFF, to = (game.scissor.w1 >> 12) & 0xFFF;
	return (to - from) * 5 > int32_t(colorWidth) * 8 && left <= from + 4 && right >= to - 8;
}

void changeCoefficients(uint32_t *c)
{
	// Four 16.16 values: the start, then the change for x, with their whole parts first.
	for (int i = 0; i < 2; i++)
	{
		uint32_t &whole = c[2 + i], &part = c[6 + i];
		const int32_t high = steeper(int32_t((whole & 0xFFFF0000u) | (part >> 16)));
		const int32_t low = steeper(int32_t((whole << 16) | (part & 0xFFFF)));
		whole = (uint32_t(high) & 0xFFFF0000u) | (uint32_t(low) >> 16);
		part = (uint32_t(high) << 16) | (uint32_t(low) & 0xFFFF);
	}
}

struct Triangle
{
	bool flat, solid, across;
	int edges; // of the picture, that it touches: the RSP cuts off what is outside
};

Triangle look(const Machine &m, const uint32_t *w)
{
	static Projection before = UNKNOWN;
	const uint32_t op = (w[0] >> 24) & 63;
	const bool perspective = (game.modes.w0 >> 19) & 1;
	const bool depth = (op & TRIANGLE_Z) && (game.modes.w1 & 0x30);
	const uint32_t *texture = w + 8 + ((op & TRIANGLE_SHADE) ? 16 : 0);
	const bool textured = op & TRIANGLE_TEXTURE;
	// How W, the second pair's first, changes: not at all on something flat that faces the screen.
	const bool varies = textured && ((texture[3] | texture[7] | texture[9] | texture[11] | texture[13] | texture[15]) & 0xFFFF0000u);

	Triangle t = {};
	t.solid = !textured;
	const Projection now = projectionNow(m);
	// What the RSP hands over now it made since the last time, so it was one or the other all along if both agree.
	if (depth) t.flat = false;
	else if (now == SMALL || before == SMALL) t.flat = true;
	else if (perspective && varies) t.flat = false;
	else if (!perspective && textured) t.flat = true;
	else if (now != UNKNOWN && now == before) t.flat = now == FLAT;
	// The early games' 3D always has depth, so this is the first piece of a text box, just after it.
	else if (knownMicrocode(m) == &FAST3D) t.flat = now == FLAT || before == FLAT;
	else t.flat = textured || !perspective;
	before = now;

	const double yl = sext<14>(w[0]) / 4.0, ym = sext<14>(w[1] >> 16) / 4.0, yh = sext<14>(w[1]) / 4.0;
	const auto x = [w](int i, double dy) { return (sext<28>(w[i]) + double(sext<30>(w[i + 1])) * dy) / 65536.0; };
	const double points[] = { x(4, 0), x(4, yl - yh), x(4, ym - yh), x(6, ym - yh), x(2, 0) };
	const double left = *std::min_element(points, points + 5), right = *std::max_element(points, points + 5);
	t.across = acrossAll(int32_t(std::max(left, -4096.0) * 4), int32_t(std::min(right, 4096.0) * 4));
	t.edges = (left <= 0) + (right >= colorWidth) + (yh <= 0) + (yl >= colorWidth * 3 / 4);
	return t;
}

void triangle(const Machine &m, unsigned words, const uint32_t *w, Output &out)
{
	const Triangle t = look(m, w);
	if (!t.flat) { seen3D = true; closing = false; }
	// Of something larger than the picture: a shade over it, or a shape closing over it, with the black around it drawn first.
	const bool piece = t.flat && seen3D && t.edges > (t.solid ? 0 : 1);
	const bool seeThrough = game.modes.w1 & 0x4000;
	if (piece && !t.across && t.solid && !seeThrough) closing = true;
	// Kept as they are: the 3D view, a sky behind it, and a fade or shade over all of it.
	const bool behind = had3D && !seen3D;
	if (!t.flat || behind || closing || piece || (t.across && (t.solid || seen3D || textureIsPicture())))
	{
		restore(out);
		out.enqueue(words, w);
		return;
	}
	uint32_t c[44];
	memcpy(c, w, words * sizeof(uint32_t));
	for (int i = 2; i < 8; i += 2)
	{
		c[i] = uint32_t(squeezed(sext<28>(c[i]), 0x10000));
		c[i + 1] = uint32_t(scaled(sext<30>(c[i + 1])));
	}
	const uint32_t op = (w[0] >> 24) & 63;
	uint32_t *next = c + 8;
	if (op & TRIANGLE_SHADE) { changeCoefficients(next); next += 16; }
	if (op & TRIANGLE_TEXTURE) { changeCoefficients(next); next += 16; }
	if (op & TRIANGLE_Z) next[1] = uint32_t(steeper(int32_t(next[1])));
	restore(out);
	put(out, SCISSOR, squeezedScissor(), rdp.scissor);
	out.enqueue(words, c);
}

void textureRectangle(const Machine &m, const uint32_t *w, Output &out)
{
	const bool flip = ((w[0] >> 24) & 63) == TEX_RECT_FLIP;
	const uint32_t mode = cycle(game.modes);
	const bool copy = mode == CYCLE_COPY;
	int32_t right = (w[0] >> 12) & 0xFFF, bottom = w[0] & 0xFFF;
	const int32_t left = (w[1] >> 12) & 0xFFF, top = w[1] & 0xFFF;
	// These two modes draw the last pixel too.
	if (copy) { right = (right & ~3) + 4; bottom = (bottom & ~3) + 4; }

	const bool across = acrossAll(left, right);
	// A sky is made of tiles that go past the sides; a room's painted background fits, and the 3D in it has to match.
	const bool behind = had3D && !seen3D && !copy && !across;
	const bool effect = right - left > int32_t(colorWidth) * 2 && textureIsPicture();
	if (effect) seen3D = true; // a view kept from before, with a menu over it
	if (mode == CYCLE_FILL || (copy && flip) || behind || effect || (across && seen3D && !copy))
	{
		restore(out);
		out.enqueue(4, w);
		return;
	}
	if (across) clearSides(out, uint32_t(top) >> 2, uint32_t(std::min<int32_t>(bottom, game.scissor.w1 & 0xFFF) + 3) >> 2);

	restore(out);
	if (copy)
	{
		// Copying can't change a picture's size, so it is drawn in the ordinary way: as it is, with nothing where it is clear.
		const bool holes = game.modes.w1 & 1;
		const uint32_t smooth = m.upscaled ? 0 : 1u << 13;
		put(out, OTHER_MODES, { (game.modes.w0 & 0xFF00C000u) | smooth | 0xCF0u, holes ? 0x00504240u : 0x0F0A4200u }, rdp.modes);
		put(out, COMBINE, { 0xFCFFFFFFu, 0xFFFCF279u }, rdp.combine);
	}
	put(out, SCISSOR, squeezedScissor(), rdp.scissor);
	if (m.upscaled) setNativeRects(out, false);

	const int32_t newLeft = std::max(squeezed(left, 4), 0), newRight = squeezed(right, 4);
	int32_t across1 = flip ? sext<16>(w[3]) : sext<16>(w[3] >> 16);
	if (copy) across1 /= 4;
	const int32_t step = steeper(across1);
	int32_t s = sext<16>(w[2] >> 16), t = sext<16>(w[2]);
	// The new left edge is on a quarter of a pixel; the texture starts where it would have on the exact one.
	const int32_t late = (newLeft * 4 - (left * 3 + int32_t(colorWidth) * 2)) * step / (16 * 32);
	(flip ? t : s) += late;
	const uint32_t steps = flip ? (w[3] & 0xFFFF0000u) | (uint32_t(step) & 0xFFFF) : uint32_t(step) << 16 | (w[3] & 0xFFFF);
	const uint32_t c[4] = {
		(w[0] & 0xFF000000u) | uint32_t(newRight) << 12 | uint32_t(std::min(bottom, 0xFFF)),
		(w[1] & 0xFF000000u) | uint32_t(newLeft) << 12 | uint32_t(top),
		uint32_t(s) << 16 | (uint32_t(t) & 0xFFFF), steps
	};
	out.enqueue(4, c);
}

void fillRectangle(const uint32_t *w, Output &out)
{
	const bool filling = cycle(game.modes) >= CYCLE_COPY;
	int32_t right = (w[0] >> 12) & 0xFFF;
	const int32_t left = (w[1] >> 12) & 0xFFF;
	if (filling) right = (right & ~3) + 4;
	restore(out);
	if (acrossAll(left, right) || (had3D && !seen3D))
	{
		out.enqueue(2, w);
		return;
	}
	put(out, SCISSOR, squeezedScissor(), rdp.scissor);
	int32_t newLeft = squeezed(left, 4), newRight = squeezed(right, 4);
	if (filling)
	{
		newLeft = (newLeft + 2) & ~3;
		newRight = std::max(((newRight + 2) & ~3) - 4, newLeft);
	}
	const uint32_t c[2] = { (w[0] & 0xFF000FFFu) | uint32_t(newRight) << 12, (w[1] & 0xFF000FFFu) | uint32_t(newLeft) << 12 };
	out.enqueue(2, c);
}
}

void reset()
{
	game = rdp = State();
	nativeRects = true;
	pictureAddress = ~0u;
	for (auto &p : pictures) p = {};
}

void command(const Machine &m, unsigned words, const uint32_t *w, Output &out)
{
	const uint32_t op = (w[0] >> 24) & 63;
	const Command c = { w[0], words > 1 ? w[1] : 0 };
	const bool on = gbaduo_wide_2d != 0;
	if (!on && wasOn) restore(out);
	wasOn = on;

	switch (op)
	{
	case SCISSOR: game.scissor = rdp.scissor = c; break;
	case OTHER_MODES: restore(out); game.modes = rdp.modes = c; break;
	case COMBINE: restore(out); game.combine = rdp.combine = c; break;
	case FILL_COLOR: restore(out); game.fill = rdp.fill = c; break;
	case TEXTURE_IMAGE: textureAddress = c.w1 & 0xFFFFFF; break;
	case MASK_IMAGE: zAddress = c.w1 & 0xFFFFFF; break;
	case SYNC_FULL: taskStart = true; break;
	case COLOR_IMAGE:
		restore(out);
		colorAddress = c.w1 & 0xFFFFFF;
		colorWidth = (c.w0 & 0x3FF) + 1;
		colorSize = (c.w0 >> 19) & 3;
		if (!onScreen(m)) break;
		keepPicture();
		if (taskStart && colorAddress != pictureAddress)
		{
			pictureAddress = colorAddress;
			had3D = seen3D;
			seen3D = closing = false;
		}
		taskStart = false;
		break;
	default:
		// The view kept for a pause menu can be where the depth buffer was.
		if (op == TEX_RECT && colorAddress == zAddress && wholePicture(m)) keepPicture();
		if (!on || !onScreen(m)) break;
		if (op >= TRIANGLE_FIRST && op <= TRIANGLE_LAST) return triangle(m, words, w, out);
		if (op == TEX_RECT || op == TEX_RECT_FLIP) return textureRectangle(m, w, out);
		if (op == FILL_RECT) return fillRectangle(w, out);
	}
	out.enqueue(words, w);
}
}
