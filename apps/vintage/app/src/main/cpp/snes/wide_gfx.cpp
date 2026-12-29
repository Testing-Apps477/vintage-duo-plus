// Wide view for the SNES, inside the snes9x library: gfx.cpp as it is, with the picture's sides drawn too.
//
// The game's own 256 columns are drawn untouched. Then the same lines are drawn twice more by the same code, with the
// console's scrolling, sprites and windows moved sideways, into pictures of their own: the columns left and right of the
// screen. Colours, layers, transparency and effects are therefore the console's. What the game has not put into video
// memory yet comes from its own map in work RAM or ROM (wide_games.cpp), put into the tilemap for just that moment.
//
// Nothing here changes the emulated console: the registers and the video memory are put back after every pass.

#include <stddef.h>
#include "snes9x.h"
#include "memmap.h"
#include "ppu.h"

#define S9xUpdateScreen vdp_update_screen
#include "gfx.cpp"
#undef S9xUpdateScreen

#include "wide_games.h"

namespace {

const int SIDES = 2;            // 0: left of the screen, 1: right of it
const int MOST = 128;           // columns to add, both sides together
const size_t PICTURE = (size_t) MAX_SNES_WIDTH_4X * MAX_SNES_HEIGHT;

/** The sprites as one side sees them, kept until the game changes them. */
struct Sprites {
    int16 x[128];
    uint8 widths[128];
    uint8 visible[128];
    decltype(SGFX::OBJLines) lines;
};

int extra;                      // columns to add; 0: off
WideView view;
uint16* pictures[SIDES];
uint8 scale[MAX_SNES_HEIGHT];   // how many columns of the picture a console column was on this row
Sprites sprites[SIDES], own;
bool unsorted = true;
bool waiting;                   // this picture has not been looked at yet
WideGame game;
WideView coming;                // [view] for the next picture, where a game is looked at below the first line

/** How the layers are set on a line, all that a side's picture depends on: for the lines where a game puts a window over them. */
struct Setup {
    bool known;
    decltype(SPPU::BG) bg;
    uint16 across[4], down[4];
    uint8 registers[0x2134 - 0x2123];
    uint8 clip[offsetof(SPPU, ForcedBlanking) - offsetof(SPPU, ClipCounts)];
    uint8 windows[4], red, green, blue;
    uint32 fixed;
};
Setup world;

Setup setup_now(uint32 line) {
    Setup now;
    now.known = true;
    memcpy(now.bg, PPU.BG, sizeof(now.bg));
    for (int bg = 0; bg < 4; bg++) { now.across[bg] = LineData[line].BG[bg].HOffset; now.down[bg] = LineData[line].BG[bg].VOffset; }
    memcpy(now.registers, Memory.FillRAM + 0x2123, sizeof(now.registers));
    memcpy(now.clip, (const uint8*) &PPU + offsetof(SPPU, ClipCounts), sizeof(now.clip));
    now.windows[0] = PPU.Window1Left; now.windows[1] = PPU.Window1Right; now.windows[2] = PPU.Window2Left; now.windows[3] = PPU.Window2Right;
    now.red = PPU.FixedColourRed; now.green = PPU.FixedColourGreen; now.blue = PPU.FixedColourBlue;
    now.fixed = GFX.FixedColour;
    return now;
}

void set_up(const Setup& as) {
    memcpy(PPU.BG, as.bg, sizeof(as.bg));
    memcpy(Memory.FillRAM + 0x2123, as.registers, sizeof(as.registers));
    memcpy((uint8*) &PPU + offsetof(SPPU, ClipCounts), as.clip, sizeof(as.clip));
    PPU.Window1Left = as.windows[0]; PPU.Window1Right = as.windows[1]; PPU.Window2Left = as.windows[2]; PPU.Window2Right = as.windows[3];
    PPU.FixedColourRed = as.red; PPU.FixedColourGreen = as.green; PPU.FixedColourBlue = as.blue;
    GFX.FixedColour = as.fixed;
}

void take(Sprites& to) {
    memcpy(to.widths, GFX.OBJWidths, sizeof(to.widths));
    memcpy(to.visible, GFX.OBJVisibleTiles, sizeof(to.visible));
    memcpy(to.lines, GFX.OBJLines, sizeof(to.lines));
}

void put(const Sprites& from) {
    memcpy(GFX.OBJWidths, from.widths, sizeof(from.widths));
    memcpy(GFX.OBJVisibleTiles, from.visible, sizeof(from.visible));
    memcpy(&GFX.OBJLines[GFX.StartY], &from.lines[GFX.StartY], (GFX.EndY - GFX.StartY + 1) * sizeof(from.lines[0]));
}

int shift_of(int side) { return side == 0 ? -view.left : view.right; }

void place_sprites(const Sprites& at) { for (int i = 0; i < 128; i++) PPU.OBJ[i].HPos = at.x[i]; }

void sort_sprites() {
    for (int i = 0; i < 128; i++) own.x[i] = PPU.OBJ[i].HPos;
    take(own);
    const uint8 over = PPU.RangeTimeOver;
    for (int side = 0; side < SIDES; side++) {
        for (int i = 0; i < 128; i++) {
            int x = (own.x[i] - shift_of(side)) & 511;
            // -256 is a special case of the console's.
            sprites[side].x[i] = (int16) (x == 256 ? 255 : x > 256 ? x - 512 : x);
        }
        place_sprites(sprites[side]);
        SetupOBJ();
        take(sprites[side]);
    }
    place_sprites(own);
    // Every line: the ones still to come are drawn from these.
    memcpy(GFX.OBJWidths, own.widths, sizeof(own.widths));
    memcpy(GFX.OBJVisibleTiles, own.visible, sizeof(own.visible));
    memcpy(GFX.OBJLines, own.lines, sizeof(own.lines));
    PPU.RangeTimeOver = over;
}

/** A window that reaches the edge of the screen reaches on past it. */
void move_window(uint8& left, uint8& right, int by) {
    if (left > right) return;
    const int rim = game.rim();
    int from = left <= rim ? 0 : left - by, to = right >= 255 - rim ? 255 : right - by;
    if (from < 0) from = 0;
    if (to > 255) to = 255;
    if (from > to) { left = 1; right = 0; return; }
    left = (uint8) from;
    right = (uint8) to;
}

void draw_lines(uint32 from, uint32 to, uint8 hidden) {
    GFX.StartY = from;
    GFX.EndY = to;
    const uint8 forced = Settings.BG_Forced;
    Settings.BG_Forced |= hidden;
    if (PPU.BGMode == 5 || PPU.BGMode == 6 || IPPU.PseudoHires ||
        ((Memory.FillRAM[0x2130] & 0x30) != 0x30 && (Memory.FillRAM[0x2130] & 2) && (Memory.FillRAM[0x2131] & 0x3f) && (Memory.FillRAM[0x212d] & 0x1f)))
        RenderScreen(TRUE);
    RenderScreen(FALSE);
    Settings.BG_Forced = forced;
}

size_t row_of(uint32 line) { return GFX.PPL == GFX.RealPPL ? line : line * 2 + (GFX.DoInterlace && S9xInterlaceField()); }

void draw_side(int side, uint32 from, uint32 to) {
    const int by = shift_of(side);
    uint16* const screen = GFX.Screen;
    GFX.Screen = pictures[side];

    for (uint32 y = from; y <= to; y++) {
        for (int bg = 0; bg < 4; bg++) LineData[y].BG[bg].HOffset += by;
        LineMatrixData[y].M7HOFS += PPU.Mode7HFlip ? -by : by;
    }
    const uint8 windows[4] = { PPU.Window1Left, PPU.Window1Right, PPU.Window2Left, PPU.Window2Right };
    ClipData clip[2][6];
    memcpy(clip, IPPU.Clip, sizeof(clip));
    move_window(PPU.Window1Left, PPU.Window1Right, by);
    move_window(PPU.Window2Left, PPU.Window2Right, by);
    S9xComputeClipWindows();
    place_sprites(sprites[side]);
    put(sprites[side]);
    // As the screen's own columns are now: 0 is the first one of this side's picture.
    const int rim = game.rim();
    if (side == 0) game.begin(from, to, 0, view.left + rim - 1);
    else game.begin(from, to, SNES_WIDTH - view.right - rim, SNES_WIDTH - 1);

    uint8 hidden[SNES_HEIGHT_EXTENDED];
    for (uint32 y = from; y <= to; y++) hidden[y] = game.hidden(y, by);
    const size_t line = GFX.PPL;
    memset(GFX.ZBuffer + from * line, 0, (to - from + 1) * line);
    memset(GFX.SubZBuffer + from * line, 0, (to - from + 1) * line);
    for (uint32 y = from; y <= to;) {
        uint32 end = y;
        while (end < to && hidden[end + 1] == hidden[y]) end++;
        draw_lines(y, end, hidden[y]);
        y = end + 1;
    }
    GFX.StartY = from;
    GFX.EndY = to;

    game.end();
    place_sprites(own);
    put(own);
    PPU.Window1Left = windows[0]; PPU.Window1Right = windows[1]; PPU.Window2Left = windows[2]; PPU.Window2Right = windows[3];
    memcpy(IPPU.Clip, clip, sizeof(clip));
    for (uint32 y = from; y <= to; y++) {
        for (int bg = 0; bg < 4; bg++) LineData[y].BG[bg].HOffset -= by;
        LineMatrixData[y].M7HOFS -= PPU.Mode7HFlip ? -by : by;
    }
    GFX.Screen = screen;

    // Past the edge of the world there is nothing.
    const int times = IPPU.RenderedScreenWidth / SNES_WIDTH, blank = (side == 0 ? view.blankLeft : view.blankRight) * times;
    const int start = side == 0 ? 0 : IPPU.RenderedScreenWidth - blank;
    if (blank) for (uint32 y = from; y <= to; y++) memset(pictures[side] + row_of(y) * GFX.RealPPL + start, 0, blank * sizeof(uint16));

    // The columns the game keeps black at the screen's own edges would stand as bars between the screen and its sides.
    if (rim) for (uint32 y = from; y <= to; y++) {
        const size_t row = row_of(y) * GFX.RealPPL;
        const int at = (side == 0 ? 0 : SNES_WIDTH - rim) * times;
        memcpy(GFX.Screen + row + at, pictures[side] + row + at - by * times, rim * times * sizeof(uint16));
    }
}

}

extern "C" void S9xUpdateScreen(void) {
    const uint32 first = IPPU.PreviousLine;
    const bool moved = IPPU.OBJChanged || IPPU.InterlaceOBJ || first == 0;
    vdp_update_screen();
    if (!extra || GFX.StartY != first || GFX.EndY < GFX.StartY) return;
    const uint32 from = GFX.StartY, to = GFX.EndY;
    const int left = view.left;
    if (first == 0) {
        if (waiting) coming = game.frame(extra);
        waiting = true;
        view = coming;
    }
    if (waiting && to >= game.settled() && !game.window()) {
        coming = game.frame(extra);
        waiting = false;
        if (first == 0) view = coming;
    }
    if (!waiting && game.settled() && !game.window() && !PPU.ForcedBlanking) world = setup_now(to);
    const bool draw = view.shown && !PPU.ForcedBlanking;
    for (uint32 y = from; y <= to; y++) {
        const size_t row = row_of(y);
        if (row >= MAX_SNES_HEIGHT) continue;
        scale[row] = draw ? (uint8) (IPPU.RenderedScreenWidth / SNES_WIDTH) : 0;
    }
    if (!draw) { unsorted = true; return; }
    if (moved || unsorted || view.left != left) sort_sprites();
    unsorted = false;
    // Beside a window that is over the world the world goes on, as it was where there was no window.
    const bool over = game.window() && world.known;
    if (game.window() && !over) return;
    static decltype(SLineData::BG) scrolled[SNES_HEIGHT_EXTENDED];
    Setup covered;
    if (over) {
        covered = setup_now(from);
        set_up(world);
        for (uint32 y = from; y <= to; y++) {
            memcpy(scrolled[y], LineData[y].BG, sizeof(scrolled[y]));
            for (int bg = 0; bg < 4; bg++) { LineData[y].BG[bg].HOffset = world.across[bg]; LineData[y].BG[bg].VOffset = world.down[bg]; }
        }
    }
    for (int side = 0; side < SIDES; side++) if (shift_of(side)) draw_side(side, from, to);
    if (over) {
        set_up(covered);
        for (uint32 y = from; y <= to; y++) memcpy(LineData[y].BG, scrolled[y], sizeof(scrolled[y]));
    }
}

#ifdef _WIN32
#define SHARED extern "C" __declspec(dllexport)
#else
#define SHARED extern "C" __attribute__((visibility("default")))
#endif

/** How many columns to add to the screen's 256, both sides together; 0 turns the wide view off. Returns how many it will be. */
SHARED int retro_vdp_wide_set(int columns) {
    columns = columns < 0 ? 0 : columns > MOST ? MOST : columns & ~1;
    if (!game.choose()) columns = 0;
    for (int side = 0; side < SIDES && columns; side++) {
        if (!pictures[side]) pictures[side] = (uint16*) calloc(PICTURE, sizeof(uint16));
        if (!pictures[side]) columns = 0;
    }
    memset(scale, 0, sizeof(scale));
    unsorted = true;
    waiting = false;
    world.known = false;
    coming = view = { false, columns / 2, columns - columns / 2, 0, 0 };
    extra = columns;
    return extra;
}

/** How many of the added columns are left of the screen now; the sides are black where retro_vdp_wide_row has nothing. */
SHARED int retro_vdp_wide_left(void) { return view.left; }

static bool find_row(const void* row, size_t& y) {
    const ptrdiff_t at = (const uint16*) row - GFX.Screen;
    if (!extra || at < 0) return false;
    y = (size_t) at / GFX.RealPPL;
    return y < MAX_SNES_HEIGHT && scale[y];
}

/**
 * The columns to add to one row of the core's own last picture, the one that starts at [row]: RGB565, on [side] 0 (left)
 * or 1 (right) of it. [count] is how many of the console's columns they are, [times] how many of the picture's each is.
 * NULL where there is nothing to show.
 */
SHARED const uint16_t* retro_vdp_wide_row(const void* row, int side, int* count, int* times) {
    size_t y;
    if (!find_row(row, y)) return NULL;
    *times = scale[y];
    *count = side == 0 ? view.left : extra - view.left;
    const uint16* line = pictures[side] + y * GFX.RealPPL;
    return side == 0 ? line : line + (SNES_WIDTH - *count) * scale[y];
}
