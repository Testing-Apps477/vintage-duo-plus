/*
 * Wide view for the NES, inside the FCEUmm library: ppu.c as it is, with the background beside the screen drawn too.
 *
 * The console keeps two screens' worth of background, and a game that scrolls sideways has the next columns ready before
 * they come on and leaves the last ones where they were. They are read as each line begins, with the scrolling, tiles and
 * colours of that line. The console can't have sprites off the screen, so there are none beside it.
 *
 * Nothing here changes the emulated console.
 */

#include "fceu-types.h"
#include "x6502.h"

static void line_begins(void);

/* The CPU's first run of a line: everything is set for it by then. */
#define X6502_Run(cycles) ((cycles) == 256 ? line_begins() : (void) 0, (X6502_Run)(cycles))
#include "ppu.c"
#undef X6502_Run

#define SCREEN 256
#define LINES 240
#define MOST 104  /* the columns the games below have ready on either side */
#define AGREE 2   /* frames in a row before the sides show */
#define GONE 90   /* frames without them after which the screen goes back to the middle */
#define SLIDE 6   /* columns a frame the screen moves to its place in the picture */

static const uint32_t SUPER_MARIO_BROS = 0xD445F698u; /* CRC32 without the header */

static int extra;               /* columns to add; 0: off */
static int left;                /* of those, the ones before the screen */
static int blankLeft, blankRight; /* the outermost ones: past the world's edge */
static int playing, gone;       /* frames in a row with and without a world to show */
static int from, last;          /* where in the level it was entered, and where the screen was in the last frame */
static bool shown[LINES];
static uint16_t beside[LINES][MOST];

static void slide(int to) {
    if (left < to) left = left + SLIDE < to ? left + SLIDE : to;
    else left = left - SLIDE > to ? left - SLIDE : to;
}

static int within(int value, int most) { return value < 0 ? 0 : value > most ? most : value; }

/* Super Mario Bros. */
static void frame_begins(void) {
    const int x = RAM[0x071A] * 256 + RAM[0x071C], mode = RAM[0x0770];
    const bool good = mode == 2 || (mode == 1 && RAM[0x0772] == 3);
    if (!good || x - last > 8 || last - x > 8) { playing = 0; from = x; }
    last = x;
    if (good) playing++;
    if (playing < AGREE) {
        if (gone < GONE) gone++;
        else slide(extra / 2);
        return;
    }
    /* A room or the end of a level, where the screen stops: what comes after it is another place. */
    const int start = x - extra / 2;
    const bool fell = RAM[0x00B5] > 1;
    const bool stops = (RAM[0x0723] && !fell) || mode == 2;
    int wanted = extra / 2;
    if (stops && x - from < extra) wanted = (extra + x - from) / 2;
    else if (stops) wanted = extra;
    else if (start < from) wanted = x - from;
    if (gone >= GONE) left = wanted;
    else slide(wanted);
    gone = 0;
    blankLeft = within(from - (x - left), left);
    blankRight = stops ? extra - left : 0;
}

static uint16_t color_of(uint8_t index) {
    const pal* c = &palo[index & ((PPU[1] & 1) ? 0x30 : 0x3f)];
    return (uint16_t) (c->r >> 3 << 11 | c->g >> 2 << 5 | c->b >> 3);
}

static void line_begins(void) {
    if (!extra || scanline >= LINES) return;
    if (scanline == 0) frame_begins();
    shown[scanline] = playing >= AGREE;
    if (!shown[scanline]) return;
    uint16_t* out = beside[scanline];
    const bool bar = scanline < 32 || !ScreenON; /* the status bar doesn't scroll and is one screen wide */
    const int fine = (RefreshAddr >> 12) & 7, row = (RefreshAddr >> 5) & 31;
    /* The line's first tiles may be drawn already. */
    const int scroll = ((RefreshAddr >> 10) & 1) * SCREEN + ((int) (RefreshAddr & 31) - firsttile) * 8 + XOffset;
    const uint16_t behind = color_of(PALRAM[0]);
    for (int i = 0; i < extra; i++) {
        if (i < blankLeft || i >= extra - blankRight) { out[i] = 0; continue; }
        if (bar) { out[i] = behind; continue; }
        const int x = (scroll + (i < left ? i - left : SCREEN + i - left)) & (2 * SCREEN - 1);
        const uint8_t* names = vnapage[((RefreshAddr >> 10) & 2) | (x >> 8)];
        const int column = (x & 255) >> 3, bit = 7 - (x & 7);
        const uint8_t* tile = VRAMADR((uint32_t) (((PPU[0] & 0x10) << 8) + names[row * 32 + column] * 16 + fine));
        const int pixel = (tile[0] >> bit & 1) | (tile[8] >> bit & 1) << 1;
        const int part = names[0x3c0 + (row >> 2) * 8 + (column >> 2)] >> ((column & 2) + (row & 2) * 2) & 3;
        out[i] = pixel ? color_of(PALRAM[part * 4 + pixel]) : behind;
    }
}

#ifdef _WIN32
#define SHARED __declspec(dllexport)
#else
#define SHARED __attribute__((visibility("default")))
#endif

/*
 * How many columns to add to the screen's 256, both sides together; 0 turns the wide view off. [crc32]: the game's, without
 * its header. Returns how many it will be: 0 for a game that isn't known.
 */
SHARED int retro_vdp_wide_set(int columns, uint32_t crc32) {
    extra = crc32 == SUPER_MARIO_BROS ? within(columns, MOST) & ~1 : 0;
    left = extra / 2;
    playing = 0;
    gone = GONE;
    memset(shown, 0, sizeof(shown));
    return extra;
}

/* How many of the added columns are left of the screen now. */
SHARED int retro_vdp_wide_left(void) { return left; }

/* The added columns of one of the console's 240 lines, first the ones left of the screen: RGB565. NULL: nothing to show. */
SHARED const uint16_t* retro_vdp_wide_row(int line) {
    return extra && line >= 0 && line < LINES && shown[line] ? beside[line] : NULL;
}
