#include "wide_games.h"
#include "memmap.h"
#include "ppu.h"
#include "gfx.h"
#include <stdlib.h>
#include <string.h>

extern struct SLineData LineData[];

namespace {

int ram8(uint32 at) { return Memory.RAM[at & 0x1ffff]; }
int ram16(uint32 at) { return ram8(at) | ram8(at + 1) << 8; }

/** Where in video memory layer [bg] has the tile at tilemap pixel ([x], [y]). Only for layers of 8 x 8 tiles. */
uint32 tile_at(int bg, int x, int y) {
    const int tx = (x >> 3) & 63, ty = (y >> 3) & 63, size = PPU.BG[bg].SCSize;
    uint32 word = PPU.BG[bg].SCBase + (ty & 31) * 32 + (tx & 31);
    if ((size & 1) && (tx & 32)) word += 1024;
    if ((size & 2) && (ty & 32)) word += (size & 1) ? 2048 : 1024;
    return (word << 1) & 0xffff;
}

uint16 video16(uint32 at) { return (uint16) (Memory.VRAM[at] | Memory.VRAM[at + 1] << 8); }
void video16(uint32 at, uint16 value) { Memory.VRAM[at] = (uint8) value; Memory.VRAM[at + 1] = (uint8) (value >> 8); }

/** [value] moved by whole multiples of [round] to be the nearest to [to]. */
int nearest(int value, int to, int round) {
    int off = (value - to) % round;
    if (off < 0) off += round;
    if (off >= round / 2) off -= round;
    return to + off;
}

int round16(int value) { return (value + 8) & ~15; }

struct Kept { uint16 at, value; };
Kept kept[8192];
int keptCount;

const int AGREE = 2;            // frames in a row before the sides show
const int GONE = 90;            // frames without the sides after which the screen goes back to the middle
const int SLIDE = 6;            // columns a frame the screen moves to its place in the picture

}

bool WideGame::choose() {
    static const struct { const char* title; Id id; } KNOWN[] = {
        { "SUPER MARIOWORLD", MARIO_WORLD },
        { "Super Metroid", SUPER_METROID },
        { "THE LEGEND OF ZELDA", ZELDA3 },
        { "Secret of MANA", SECRET_OF_MANA },
    };
    id = NONE;
    for (const auto& known : KNOWN) if (!strncmp(Memory.ROMName, known.title, strlen(known.title))) id = known.id;
    fieldCount = 0;
    agreed = gone = 0;
    left = -1;
    at[0].known = at[1].known = false;
    keptCount = 0;
    const uint8* ram = Memory.RAM;
    switch (id) {
        case SUPER_METROID:
            fields[fieldCount++] = { 0, 0x0911, 0x0915, 0x10002, 0, 0x07A5, 2, 0x3ff, true, false, ram + 0xA000 };
            break;
        case ZELDA3:
            fields[fieldCount++] = { 1, 0x00E2, 0x00E8, 0x2000, 64, 0, 2, 0x1fff, false, true, Memory.ROM + 0x78000 };
            break;
        case SECRET_OF_MANA:
            fields[fieldCount++] = { 0, 0x00A8, 0x00AA, 0x10000, 128, 0, 1, 0xff, false, false, ram + 0x1C000 };
            fields[fieldCount++] = { 1, 0x00AC, 0x00AE, 0x14000, 128, 0, 1, 0xff, false, false, ram + 0x1C800 };
            break;
        default: break;
    }
    return id != NONE;
}

/** Whether the game shows its world now; how far that goes across, where the screen is in it, and on which layer. */
bool WideGame::playing(Bounds& bounds, int& camera, int& bg) {
    bounds.has = false;
    bg = 0;
    if (PPU.BGMode == 7) return false;
    switch (id) {
        case MARIO_WORLD: {
            const int mode = ram8(0x0100);
            camera = ram16(0x1A);
            // Levels that go up are two screens across.
            bounds = { true, 0, (ram8(0x5B) & 1) ? 512 : ram8(0x5D) * 256 };
            return mode == 0x13 || mode == 0x14;
        }
        case SUPER_METROID:
            camera = (int16) ram16(0x0911);
            bounds = { true, 0, ram16(0x07A5) * 16 };
            return ram16(0x0998) == 8;
        case ZELDA3: {
            // In a menu or a message, the module it goes back to.
            const int module = ram8(0x10) == 0x0E ? ram8(0x010C) : ram8(0x10);
            bg = 1;
            camera = ram16(0xE2);
            if (module == 9) {
                // Not while the screen goes over into the next area.
                if (ram8(0x10) == 9 && ram8(0x11) >= 1 && ram8(0x11) <= 8) return false;
                bounds = { true, ram16(0x0604), ram16(0x0606) + 256 };
                return true;
            }
            const int whole = (ram8(0xA6) >> 1) * 2;
            bounds = { true, ram16(0x0608 + whole), ram16(0x060C + whole) + 256 };
            // Not around the lantern's light in a dark room.
            return module == 7 && !(ram8(0x0458) && ram8(0x1D));
        }
        case SECRET_OF_MANA:
            camera = ram16(0xA8);
            return true;
        default: return false;
    }
}

uint16 WideGame::entry(const WideField& field, int x, int y) const {
    int cx = x >> 4, cy = y >> 4;
    const int stride = field.stride ? field.stride : ram16(field.strideAt);
    if (field.areas) {
        // One area at a time, from its own corner.
        cx = (((x >> 3) - ram16(0x070C)) & ram16(0x070E)) >> 1;
        cy = ((y - ram16(0x0708)) & ram16(0x070A)) >> 4;
    }
    else if (cx < 0 || cx >= stride || cy < 0) return 0;
    const uint32 cell = field.grid + (cy * stride + cx) * field.cellBytes;
    if (cell >= 0x20000) return 0;
    const int value = field.cellBytes == 1 ? ram8(cell) : ram16(cell);
    int right = (x >> 3) & 1, low = (y >> 3) & 1;
    uint16 turned = 0;
    if (field.flips) {
        if (value & 0x400) { right ^= 1; turned ^= 0x4000; }
        if (value & 0x800) { low ^= 1; turned ^= 0x8000; }
    }
    const uint8* tile = field.blocks + (value & field.idMask) * 8 + (low * 2 + right) * 2;
    return (uint16) (tile[0] | tile[1] << 8) ^ turned;
}

/** Whether what the game drew on the screen is what the map says is there. */
bool WideGame::fits(const WideField& field, int dx, int dy) const {
    const int h = PPU.BG[field.bg].HOffset, v = PPU.BG[field.bg].VOffset + 1;
    const int x0 = nearest(h + dx, (int16) ram16(field.cameraX), 512), y0 = nearest(v + dy, (int16) ram16(field.cameraY), 256);
    int same = 0, all = 0;
    for (int y = 44; y < 208; y += 16) for (int x = 8; x < 248; x += 24) {
        all++;
        same += video16(tile_at(field.bg, h + x, v + y)) == entry(field, x0 + x, y0 + y);
    }
    return same * 100 >= all * 80;
}

bool WideGame::find(int index) {
    const WideField& field = fields[index];
    if (PPU.BG[field.bg].BGSize || !(PPU.BG[field.bg].SCSize & 1)) return false;
    auto& place = at[index];
    if (place.known && fits(field, place.dx, place.dy)) return true;
    const int dx = round16(ram16(field.cameraX) - PPU.BG[field.bg].HOffset) & 511, dy = round16(ram16(field.cameraY) - PPU.BG[field.bg].VOffset) & 255;
    place = { dx, dy, fits(field, dx, dy) };
    return place.known;
}

WideView WideGame::frame(int columns) {
    Bounds world;
    int camera = 0, bg = 0;
    bool good = playing(world, camera, bg);
    // A Zelda dungeon is a room at a time, all of it in the tilemap.
    if (good && !(id == ZELDA3 && ram8(0x1B))) for (int i = 0; i < fieldCount && good; i++) good = find(i);
    else at[0].known = at[1].known = false;
    agreed = good ? agreed + 1 : 0;
    // Going from one place to the next the screen waits where it is, and then moves to where it belongs.
    if (left < 0 || left > columns) left = columns / 2;
    if (agreed < AGREE) {
        if (gone < GONE) gone++;
        else slide(columns / 2);
        return { false, left, columns - left, 0, 0 };
    }
    agreed = AGREE;
    const int x = nearest(PPU.BG[bg].HOffset, camera, 256);
    int wanted = columns / 2;
    if (world.has) {
        // Near an edge of the world the picture stands still and the screen moves in it.
        const int across = SNES_WIDTH + columns, wide = world.to - world.from;
        int start = x - columns / 2;
        if (wide < across) start = world.from + (wide - across) / 2;
        else if (start < world.from) start = world.from;
        else if (start > world.to - across) start = world.to - across;
        wanted = x - start < 0 ? 0 : x - start > columns ? columns : x - start;
    }
    if (gone >= GONE) left = wanted;
    else slide(wanted);
    gone = 0;
    WideView view = { true, left, columns - left, 0, 0 };
    if (!world.has) return view;
    const int before = world.from - (x - view.left), after = x + SNES_WIDTH + view.right - world.to;
    view.blankLeft = before < 0 ? 0 : before > view.left ? view.left : before;
    view.blankRight = after < 0 ? 0 : after > view.right ? view.right : after;
    return view;
}

void WideGame::slide(int to) {
    if (left < to) left = left + SLIDE < to ? left + SLIDE : to;
    else left = left - SLIDE > to ? left - SLIDE : to;
}

uint8 WideGame::hidden(uint32 line, int moved) const {
    // Status bars and text windows are on the third layer in all these games: one screen wide and standing still, so
    // beside the screen it would show its other end. It scrolls where it is rain or fog.
    const bool bar = !(PPU.BG[2].SCSize & 1) && !((LineData[line].BG[2].HOffset - moved) & 0xff);
    return bar ? 1 << 2 : 0;
}

void WideGame::begin(uint32 from, uint32 to, int x0, int x1) {
    keptCount = 0;
    for (int i = 0; i < fieldCount; i++) {
        if (!at[i].known) continue;
        const WideField& field = fields[i];
        const int cameraX = (int16) ram16(field.cameraX), cameraY = (int16) ram16(field.cameraY);
        int lastRow = -1, lastColumn = -1;
        for (uint32 line = from; line <= to; line++) {
            const int h = LineData[line].BG[field.bg].HOffset, v = LineData[line].BG[field.bg].VOffset;
            const int row = (v + line) >> 3, column = (h + x0) >> 3;
            if (row == lastRow && column == lastColumn) continue;
            lastRow = row;
            lastColumn = column;
            const int worldX = nearest(h + at[i].dx, cameraX, 512) - h, worldY = nearest(v + at[i].dy, cameraY, 256) - v;
            for (int tile = column; tile <= (h + x1) >> 3; tile++) {
                const uint32 place = tile_at(field.bg, tile * 8, row * 8);
                const uint16 now = video16(place), wanted = entry(field, tile * 8 + worldX, row * 8 + worldY);
                if (now == wanted || keptCount == (int) (sizeof(kept) / sizeof(kept[0]))) continue;
                kept[keptCount++] = { (uint16) place, now };
                video16(place, wanted);
            }
        }
    }
}

void WideGame::end() {
    while (keptCount > 0) { keptCount--; video16(kept[keptCount].at, kept[keptCount].value); }
}
