#include "widescreen.h"

#include <string.h>

#define MAX_LINES 256

struct Line {
    uint32_t address; /* in RDRAM */
    uint16_t value;
    bool byte;
    bool test;        /* a condition for the next line */
    int place;        /* its Place, for a line that writes */
};

/* Somewhere the lines write; more than one line can. */
struct Place {
    uint32_t address;
    bool byte;
    bool wanted;       /* a line wants [value] there, this frame */
    uint16_t value;
    bool ours;         /* [written] was put there, over [original] */
    uint16_t written, original;
};

static struct Line g_lines[MAX_LINES];
static size_t g_lineCount;
static struct Place g_places[MAX_LINES];
static size_t g_placeCount;

static uint16_t get(const uint8_t* ram, uint32_t at, bool byte) {
    if (byte) return ram[at ^ 3u];
    uint16_t value;
    memcpy(&value, ram + (at ^ 2u), 2);
    return value;
}

static void put(uint8_t* ram, uint32_t at, bool byte, uint16_t value) {
    if (byte) ram[at ^ 3u] = (uint8_t) value;
    else memcpy(ram + (at ^ 2u), &value, 2);
}

static int place_of(uint32_t address, bool byte) {
    for (size_t i = 0; i < g_placeCount; i++) {
        if (g_places[i].address == address && g_places[i].byte == byte) return (int) i;
    }
    struct Place* place = &g_places[g_placeCount];
    memset(place, 0, sizeof(*place));
    place->address = address;
    place->byte = byte;
    return (int) g_placeCount++;
}

bool widescreen_set(const uint32_t* lines, size_t count) {
    g_lineCount = g_placeCount = 0;
    if (count > MAX_LINES) return false;
    for (size_t i = 0; i < count; i++) {
        uint32_t kind = lines[i * 2] >> 24;
        struct Line* line = &g_lines[i];
        line->byte = kind == 0x80 || kind == 0xD0;
        line->test = kind == 0xD0 || kind == 0xD1;
        line->address = lines[i * 2] & 0x00FFFFFFu;
        line->value = (uint16_t) (line->byte ? lines[i * 2 + 1] & 0xFFu : lines[i * 2 + 1]);
        bool known = line->test || kind == 0x80 || kind == 0x81;
        if (!known || line->address >= 0x800000u || (!line->byte && (line->address & 1u))) {
            g_placeCount = 0;
            return false;
        }
        line->place = line->test ? -1 : place_of(line->address, line->byte);
    }
    g_lineCount = count;
    return true;
}

static void find_wanted(const uint8_t* ram, size_t bytes) {
    for (size_t i = 0; i < g_placeCount; i++) g_places[i].wanted = false;
    bool skip = false;
    for (size_t i = 0; i < g_lineCount; i++) {
        const struct Line* line = &g_lines[i];
        if (line->address + 1 >= bytes) continue;
        if (line->test) {
            if (get(ram, line->address, line->byte) != line->value) skip = true;
            continue;
        }
        if (!skip) {
            g_places[line->place].wanted = true;
            g_places[line->place].value = line->value;
        }
        skip = false;
    }
}

void widescreen_service(uint32_t* memory, size_t bytes, bool on, widescreen_changed changed) {
    uint8_t* ram = (uint8_t*) memory;
    if (on) find_wanted(ram, bytes);
    for (size_t i = 0; i < g_placeCount; i++) {
        struct Place* place = &g_places[i];
        if (place->address + 1 >= bytes) continue;
        uint16_t now = get(ram, place->address, place->byte);
        /* The game has put something of its own there since. */
        if (place->ours && now != place->written) place->ours = false;
        uint16_t next = now;
        if (!on) {
            if (place->ours) next = place->original;
            place->ours = false;
        } else if (place->wanted && now != place->value) {
            if (!place->ours) place->original = now;
            place->ours = true;
            next = place->written = place->value;
        }
        if (next == now) continue;
        put(ram, place->address, place->byte, next);
        changed(0x80000000u | (place->address & ~3u), 4);
    }
}

void widescreen_clean(void* memory, size_t bytes) {
    for (size_t i = 0; i < g_placeCount; i++) {
        const struct Place* place = &g_places[i];
        if (!place->ours || place->address + 1 >= bytes) continue;
        if (get(memory, place->address, place->byte) == place->written) put(memory, place->address, place->byte, place->original);
    }
}
