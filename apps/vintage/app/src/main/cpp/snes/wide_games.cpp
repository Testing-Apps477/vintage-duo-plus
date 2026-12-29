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

/** Layer [bg]'s position on the last line drawn: a game may be halfway through setting it for the next one. */
int across(int bg) { return LineData[GFX.EndY].BG[bg].HOffset; }
int down(int bg) { return LineData[GFX.EndY].BG[bg].VOffset - 1; }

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
        { "FINAL FANTASY 3", FINAL_FANTASY_3 },
        { "CHRONO TRIGGER", CHRONO_TRIGGER },
        { "ILLUSION OF GAIA", ILLUSION_OF_GAIA },
        { "EARTH BOUND", EARTHBOUND },
        { "DONKEY KONG COUNTRY", DONKEY_KONG_COUNTRY },
    };
    id = NONE;
    for (const auto& known : KNOWN) if (!strncmp(Memory.ROMName, known.title, strlen(known.title))) id = known.id;
    if (id == DONKEY_KONG_COUNTRY && strchr(Memory.ROMName, '3')) id = NONE; // the third game, which is another one
    fieldCount = 0;
    agreed = gone = 0;
    left = -1;
    for (auto& place : at) place.known = false;
    keptCount = 0;
    const uint8* ram = Memory.RAM;
    switch (id) {
        case SUPER_METROID:
            fields[fieldCount++] = { 0, 0x0911, 0x0915, 0x10002, 0, 0x07A5, 2, 0x3ff, true, WideField::PLAIN, ram + 0xA000 };
            break;
        case ZELDA3:
            fields[fieldCount++] = { 1, 0x00E2, 0x00E8, 0x2000, 64, 0, 2, 0x1fff, false, WideField::AREA, Memory.ROM + 0x78000 };
            break;
        case SECRET_OF_MANA:
            fields[fieldCount++] = { 0, 0x00A8, 0x00AA, 0x10000, 128, 0, 1, 0xff, false, WideField::PLAIN, ram + 0x1C000 };
            fields[fieldCount++] = { 1, 0x00AC, 0x00AE, 0x14000, 128, 0, 1, 0xff, false, WideField::PLAIN, ram + 0x1C800 };
            break;
        case FINAL_FANTASY_3:
            fields[fieldCount++] = { 0, 0x005C, 0x0060, 0x10000, 256, 0, 1, 0xff, false, WideField::PLAIN, ram + 0x1C000, true, 0, 0x0086 };
            fields[fieldCount++] = { 1, 0x0064, 0x0068, 0x14000, 256, 0, 1, 0xff, false, WideField::PLAIN, ram + 0x1C800, true, 0, 0x0088 };
            fields[fieldCount++] = { 2, 0x006C, 0x0070, 0x18000, 256, 0, 1, 0x3f, false, WideField::SMOKE, ram + 0x1D000, false, 0, 0x008A };
            break;
        case CHRONO_TRIGGER: // the overworld
            fields[fieldCount++] = { 0, 0x0020, 0x0026, 0x4000, 96, 0, 1, 0xff, false, WideField::PLAIN, ram + 0x3000 };
            fields[fieldCount++] = { 1, 0x0022, 0x0028, 0x5800, 96, 0, 1, 0xff, false, WideField::PLAIN, ram + 0x3800 };
            break;
        case ILLUSION_OF_GAIA:
            fields[fieldCount++] = { 0, 0x068A, 0x068E, 0xA000, 0, 0, 1, 0xff, false, WideField::PLAIN, ram + 0x2000, false, 0x0692 };
            fields[fieldCount++] = { 1, 0x068C, 0x0690, 0xC000, 0, 0, 1, 0xff, false, WideField::PLAIN, ram + 0x2800, false, 0x0694 };
            break;
        case EARTHBOUND:
            fields[fieldCount++] = { 0, 0x0031, 0x0033, 0, 0, 0, 0, 0, false, WideField::SECTORS, ram + 0x18000 };
            fields[fieldCount++] = { 1, 0x0035, 0x0037, 0, 0, 0, 0, 0, false, WideField::SECTORS_FRONT, ram + 0x18000 };
            break;
        case DONKEY_KONG_COUNTRY: // the layer behind it is in the tilemap whole, and repeats
            fields[fieldCount++] = { 0, 0x00EF, 0, 0, 0, 0, 0, 0, false, WideField::COLUMNS, nullptr };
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
        case FINAL_FANTASY_3:
            camera = (int16) ram16(0x5C);
            bounds = { true, 0, (ram8(0x86) + 1) * 16 };
            return true;
        case CHRONO_TRIGGER:
            camera = ram16(0x20);
            bounds = { true, 0, 96 * 16 };
            return true;
        case ILLUSION_OF_GAIA:
            camera = ram16(0x068A);
            bounds = { true, 0, ram16(0x0692) };
            return true;
        case EARTHBOUND:
            camera = (int16) ram16(0x31);
            return true;
        case DONKEY_KONG_COUNTRY:
            camera = position(fields[0], false);
            bounds = { true, ram16(0x1B23), ram16(0x1B25) + SNES_WIDTH };
            return true;
        default: return false;
    }
}

/** Where in its world the game has [field]'s layer, across or [down]. */
int WideGame::position(const WideField& field, bool down) const {
    // Donkey Kong Country: the column of blocks to load on the left is what it keeps, a block before the screen.
    if (field.kind == WideField::COLUMNS) return down ? ::down(field.bg) : (uint16) (ram16(field.cameraX) + 32);
    return (int16) ram16(down ? field.cameraY : field.cameraX);
}

/** A level of Donkey Kong Country: columns of 16 blocks of 4 x 4 tiles, from the cartridge. */
uint16 WideGame::column_entry(int x, int y) const {
    const uint32 bank = (uint32) (ram8(0xD5) & 0x3f) << 16;
    if (x < 0 || x > 0xffff || y < 0 || y > 511) return 0;
    const uint32 cell = bank | ((ram16(0xD3) + (x & ~31) + (y >> 5) * 2) & 0xffff);
    if (cell + 1 >= Memory.CalculatedSize) return 0;
    const int value = Memory.ROM[cell] | Memory.ROM[cell + 1] << 8;
    int across = x >> 3 & 3, down = y >> 3 & 3;
    if (value & 0x4000) across ^= 3;
    if (value & 0x8000) down ^= 3;
    const uint32 tile = bank + ram16(0x1B11) + (value & 0x3fff) * 32 + (down * 4 + across) * 2;
    if (tile + 1 >= Memory.CalculatedSize) return 0;
    return (uint16) (Memory.ROM[tile] | Memory.ROM[tile + 1] << 8) ^ (value & 0xC000);
}

/**
 * The world of EarthBound: 256 x 320 blocks of 4 x 4 tiles, all its places side by side. Every 8 x 4 blocks have a set
 * of tiles; the game leaves out the ones with another set than where it is, as they belong to another place.
 */
uint16 WideGame::sector_entry(const WideField& field, int x, int y) const {
    static const uint32 ROWS[8] = { 0x160000, 0x162800, 0x165000, 0x168000, 0x16A800, 0x16D000, 0x170000, 0x172800 };
    const auto set_at = [](int bx, int by) { return Memory.ROM[0x17A800 + (by >> 2) * 32 + (bx >> 3)] >> 3; };
    const int bx = x >> 5, by = y >> 5;
    const int middleX = ((int16) ram16(field.cameraX) + SNES_WIDTH / 2) >> 5, middleY = ((int16) ram16(field.cameraY) + 112) >> 5;
    if (middleX < 0 || middleX > 255 || middleY < 0 || middleY > 319) return 0;
    int block = 0;
    if (bx >= 0 && bx < 256 && by >= 0 && by < 320 && set_at(bx, by) == set_at(middleX, middleY)) {
        const uint32 at = (by >> 3) * 256 + bx;
        block = Memory.ROM[ROWS[by & 7] + at] | (Memory.ROM[((by & 4) ? 0x178000 : 0x175000) + at] >> (by & 3) * 2 & 3) << 8;
    }
    const uint8* tile = field.blocks + block * 32 + ((y >> 3 & 3) * 4 + (x >> 3 & 3)) * 2;
    const uint16 value = (uint16) (tile[0] | tile[1] << 8);
    return field.kind == WideField::SECTORS ? value : (value & 0x3ff) < 384 ? value | 0x2000 : 0;
}

uint16 WideGame::entry(const WideField& field, int x, int y) const {
    if (field.kind == WideField::SECTORS || field.kind == WideField::SECTORS_FRONT) return sector_entry(field, x, y);
    if (field.kind == WideField::COLUMNS) return column_entry(x, y);
    int cx = x >> 4, cy = y >> 4;
    const int stride = field.pagesWide ? ram16(field.pagesWide) >> 4 : field.stride ? field.stride : ram16(field.strideAt);
    if (field.kind == WideField::AREA) {
        // One area at a time, from its own corner.
        cx = (((x >> 3) - ram16(0x070C)) & ram16(0x070E)) >> 1;
        cy = ((y - ram16(0x0708)) & ram16(0x070A)) >> 4;
    }
    else if (field.wrap) {
        cx &= ram8(field.wrap);
        cy &= ram8(field.wrap + 1);
    }
    else if (cx < 0 || cx >= stride || cy < 0) return 0;
    const int place = field.pagesWide ? ((cy >> 4) * (stride >> 4) + (cx >> 4)) * 256 + (cy & 15) * 16 + (cx & 15) : cy * stride + cx;
    const uint32 cell = field.grid + place * field.cellBytes;
    if (cell >= 0x20000) return 0;
    const int value = field.cellBytes == 1 ? ram8(cell) : ram16(cell);
    int right = (x >> 3) & 1, low = (y >> 3) & 1;
    uint16 turned = 0;
    if (field.flips) {
        if (value & 0x400) { right ^= 1; turned ^= 0x4000; }
        if (value & 0x800) { low ^= 1; turned ^= 0x8000; }
    }
    if (field.kind == WideField::SMOKE) {
        // Four tiles in a row each, with the colours of each block in a table; the top bits turn it over.
        if (value & 0x40) right ^= 1;
        if (value & 0x80) low ^= 1;
        const int block = value & field.idMask;
        return (uint16) (((value & 0xc0) | (field.blocks[block] & 0x1c) | (ram8(0x36) & 0x20)) << 8 | (block * 4 + low * 2 + right));
    }
    const int block = value & field.idMask, corner = low * 2 + right;
    const uint8* tile = field.blocks + (field.planar ? (corner * 256 + block) * 2 : block * 8 + corner * 2);
    return (uint16) (tile[0] | tile[1] << 8) ^ turned;
}

/** Whether what the game drew on the screen is what the map says is there. */
bool WideGame::fits(const WideField& field, int dx, int dy) const {
    const int h = across(field.bg), v = down(field.bg) + 1;
    const int x0 = nearest(h + dx, position(field, false), 512), y0 = nearest(v + dy, position(field, true), 256);
    int same = 0, all = 0;
    for (int y = 44; y < 208; y += 16) for (int x = 8; x < 248; x += 24) {
        all++;
        same += video16(tile_at(field.bg, h + x, v + y)) == entry(field, x0 + x, y0 + y);
    }
    return same * 100 >= all * 80;
}

bool WideGame::find(int index) {
    const WideField& field = fields[index];
    if (PPU.BG[field.bg].BGSize) return false;
    auto& place = at[index];
    if (id >= FINAL_FANTASY_3) {
        // The game scrolls the layer by its own position as it is.
        place = { 0, 0, fits(field, 0, 0) };
        return place.known;
    }
    if (place.known && fits(field, place.dx, place.dy)) return true;
    const int dx = round16(ram16(field.cameraX) - across(field.bg)) & 511, dy = round16(ram16(field.cameraY) - down(field.bg)) & 255;
    place = { dx, dy, fits(field, dx, dy) };
    return place.known;
}

WideView WideGame::frame(int columns) {
    Bounds world;
    int camera = 0, bg = 0;
    bool good = playing(world, camera, bg);
    // A Zelda dungeon is a room at a time, all of it in the tilemap.
    if (good && !(id == ZELDA3 && ram8(0x1B))) for (int i = 0; i < fieldCount && good; i++) good = find(i) || fields[i].kind == WideField::SMOKE;
    else for (auto& place : at) place.known = false;
    agreed = good ? agreed + 1 : 0;
    // Going from one place to the next the screen waits where it is, and then moves to where it belongs.
    if (left < 0 || left > columns) left = columns / 2;
    if (agreed < AGREE) {
        if (gone < GONE) gone++;
        else slide(columns / 2);
        return { false, left, columns - left, 0, 0 };
    }
    agreed = AGREE;
    const int x = nearest(across(bg), camera, 256);
    int wanted = columns / 2;
    if (world.has) {
        // Near an edge of the world the picture stands still and the screen moves in it.
        const int all = SNES_WIDTH + columns, wide = world.to - world.from;
        int start = x - columns / 2;
        if (wide < all) start = world.from + (wide - all) / 2;
        else if (start < world.from) start = world.from;
        else if (start > world.to - all) start = world.to - all;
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

bool WideGame::window() const { return id == FINAL_FANTASY_3 && PPU.BGMode == 1 && PPU.BG[0].SCBase == 0x4000; }

uint8 WideGame::hidden(uint32 line, int moved) const {
    for (int i = 0; i < fieldCount; i++) if (fields[i].kind == WideField::SMOKE) return at[i].known ? 0 : 1 << fields[i].bg;
    if (id == DONKEY_KONG_COUNTRY) return 0;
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
        const int cameraX = position(field, false), cameraY = position(field, true);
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
