// What the wide view (wide_gfx.cpp) knows about each game: when there is a world to show beside the screen, how far it
// goes, and where the game keeps the map of it.

#ifndef VDP_WIDE_GAMES_H
#define VDP_WIDE_GAMES_H

#include "snes9x.h"

/** A background layer whose whole map the game keeps in work RAM, as cells that each name a block of 2 x 2 tiles. */
struct WideField {
    int bg;                 // the console's layer, 0 to 3
    uint32 cameraX, cameraY; // where the game keeps the layer's position in the world, in pixels (work RAM)
    uint32 grid;            // the cells (work RAM), row after row
    int stride;             // cells a row; 0: read from [strideAt]
    uint32 strideAt;
    int cellBytes;          // 1 or 2
    uint16 idMask;          // block = cell & idMask
    bool flips;             // cell bits 10 and 11 turn the block over
    bool areas;             // the cells are one area of A Link to the Past's world
    const uint8* blocks;    // 4 tilemap entries a block: top left, top right, bottom left, bottom right
};

/** How the picture lies this frame: [left] columns before the screen and the rest after it, some of them past the world's edge. */
struct WideView {
    bool shown;
    int left, right;
    int blankLeft, blankRight; // of those, the outermost ones: black
};

struct WideGame {
    /** Looks at the loaded game; false when nothing is known about it. */
    bool choose();
    /** Once a frame, before its first line is drawn. [columns]: how many there are to add in all. */
    WideView frame(int columns);
    /** The layers to leave out beside the screen on [line], a bit each. The line is [moved] columns off its place now. */
    uint8 hidden(uint32 line, int moved) const;
    /** Puts what belongs beside the screen into the tilemaps, for lines [from] to [to] and screen columns [x0] to [x1]. */
    void begin(uint32 from, uint32 to, int x0, int x1);
    /** Takes it out again. */
    void end();

private:
    enum Id { NONE, MARIO_WORLD, SUPER_METROID, ZELDA3, SECRET_OF_MANA };
    Id id = NONE;
    WideField fields[2];
    int fieldCount = 0;
    /** From a layer's tilemap to the world, in pixels. */
    struct { int dx, dy; bool known; } at[2];
    int agreed = 0, gone = 0;   // frames in a row with and without the sides
    int left = -1;              // columns before the screen
    void slide(int to);

    struct Bounds { bool has; int from, to; };
    bool playing(Bounds& bounds, int& camera, int& bg);
    bool fits(const WideField& field, int dx, int dy) const;
    bool find(int index);
    uint16 entry(const WideField& field, int x, int y) const;
};

#endif
