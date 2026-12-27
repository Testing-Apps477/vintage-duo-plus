/*
 * Wide view for the NES, inside the FCEUmm library: ppu.c as it is, with the background beside the screen drawn too.
 *
 * The console keeps two screens' worth of background, and a game that scrolls sideways has the next columns ready before
 * they come on and leaves the last ones where they were. They are read as each line begins, with the scrolling, tiles and
 * colours of that line. The console can't have sprites off the screen, so there are none beside it.
 *
 * Zelda II only keeps a few columns ready, but it has the map of the whole area in the cartridge's memory: what is beside
 * the screen is read from there.
 *
 * Nothing here changes the emulated console.
 */

#include "fceu-types.h"
#include "fceu.h"
#include "x6502.h"
#include "cart.h"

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
static const uint32_t ZELDA_2 = 0xBA322865u;

static bool zelda;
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
static void mario_begins(void) {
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

/* Zelda II: caves, towns and palaces. The overworld is drawn with a border around one screen, and has nothing beside it. */
static int camera, width;       /* where the screen is in the area, and how wide that is */
static const uint8_t* map;      /* 16 x 13 blocks for each screen of the area */
static const uint8_t* blocks;   /* the bank with their tiles, at 0x8000 */

static void zelda_begins(void) {
    const int bank = RAM[0x0769];
    const uint8_t* memory = Page[0x6000 >> 11];
    camera = RAM[0x072A] * 256 + RAM[0x072C];
    width = (RAM[0x00D1] + 1) * SCREEN;
    const bool good = RAM[0x0736] == 0x0B && bank >= 1 && bank <= 5 && memory && camera + SCREEN <= width && width <= 4 * SCREEN;
    playing = good ? playing + 1 : 0;
    if (playing < AGREE) {
        /* The screen has been black before the overworld, so it can go straight to the middle. */
        if (RAM[0x0736] == 5) { gone = GONE; left = extra / 2; }
        else if (gone < GONE) gone++;
        else slide(extra / 2);
        return;
    }
    map = memory + 0x6000;
    blocks = PRGptr[0] + bank * 0x4000;
    const int after = width - SCREEN - camera;
    int wanted = extra / 2;
    if (width - SCREEN < extra) wanted = (extra + camera - after) / 2;
    else if (camera < extra / 2) wanted = camera;
    else if (after < extra / 2) wanted = extra - after;
    if (gone >= GONE) left = wanted;
    else slide(wanted);
    gone = 0;
}

/* RGB565, rounded as the library does for the screen itself. */
static uint16_t color_of(uint8_t index) {
    const pal* c = &palo[index & ((PPU[1] & 1) ? 0x30 : 0x3f)];
    return (uint16_t) ((c->r * 31 + 127) / 255 << 11 | (c->g * 63 + 127) / 255 << 5 | (c->b * 31 + 127) / 255);
}

/* The colour of a place in the area, which is below the status bar and [width] wide. [behind]: the colour of nothing. */
static uint16_t zelda_color(int x, int y, uint16_t behind) {
    const uint8_t block = map[(x >> 8) * 0xD0 + (y >> 4) * 16 + (x >> 4 & 15)];
    const uint8_t* table = blocks + 0x0500 + (block >> 6) * 2;
    const int tiles = (table[0] | table[1] << 8) - 0x8000 + (block & 0x3f) * 4;
    if (tiles < 0 || tiles >= 0x4000 - 4) return behind;
    const uint8_t name = blocks[tiles + (x >> 3 & 1) * 2 + (y >> 3 & 1)];
    const uint8_t* tile = VRAMADR((uint32_t) (((PPU[0] & 0x10) << 8) + name * 16 + (y & 7)));
    const int bit = 7 - (x & 7), pixel = (tile[0] >> bit & 1) | (tile[8] >> bit & 1) << 1;
    return pixel ? color_of(PALRAM[(block >> 6) * 4 + pixel]) : behind;
}

static void line_begins(void) {
    if (!extra || scanline >= LINES) return;
    if (scanline == 0) zelda ? zelda_begins() : mario_begins();
    shown[scanline] = playing >= AGREE;
    if (!shown[scanline]) return;
    uint16_t* out = beside[scanline];
    const bool bar = scanline < 32 || !ScreenON; /* the status bar doesn't scroll and is one screen wide */
    const int fine = (RefreshAddr >> 12) & 7, row = (RefreshAddr >> 5) & 31;
    /* The line's first tiles may be drawn already. */
    const int scroll = ((RefreshAddr >> 10) & 1) * SCREEN + ((int) (RefreshAddr & 31) - firsttile) * 8 + XOffset;
    const uint16_t behind = color_of(PALRAM[0]);
    if (zelda) {
        /* The line's own scrolling says where it is in the area, to the nearest two screens. */
        const int first = camera + ((scroll - camera + SCREEN) & (2 * SCREEN - 1)) - SCREEN;
        for (int i = 0; i < extra; i++) {
            const int x = (bar ? camera : first) + (i < left ? i - left : SCREEN + i - left);
            if (x < 0 || x >= width) out[i] = 0;
            else out[i] = bar ? behind : zelda_color(x, scanline - 32, behind);
        }
        return;
    }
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
    zelda = crc32 == ZELDA_2;
    extra = zelda || crc32 == SUPER_MARIO_BROS ? within(columns, MOST) & ~1 : 0;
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
