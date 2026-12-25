// art.c (the pictures N64 packs draw from the game's data) on made-up data: what each format gives,
// a frame, a small area from above, and damaged data. Built with AddressSanitizer by run.sh.

#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "art.h"

static int failures;

static void check(bool ok, const char* what) {
    if (!ok) failures++;
    printf("%s  %s\n", ok ? "ok  " : "FAIL", what);
}

static uint32_t next_random(uint32_t* state) {
    *state = *state * 1664525u + 1013904223u;
    return *state >> 8;
}

/** [size] bytes with nothing after them, so reading past the end is caught. */
static uint8_t* random_bytes(size_t size, uint32_t* state) {
    uint8_t* p = malloc(size ? size : 1);
    for (size_t i = 0; i < size; i++) p[i] = (uint8_t) next_random(state);
    return p;
}

static void test_yaz0(void) {
    /* "AB" and then a run of 8 from 2 back: ABABABABAB */
    static const uint8_t packed[] = {'Y', 'a', 'z', '0', 0, 0, 0, 10, 0, 0, 0, 0, 0, 0, 0, 0, 0xC0, 'A', 'B', 0x60, 0x01};
    uint8_t out[10];
    check(art_yaz0(packed, sizeof(packed), out, sizeof(out)) && memcmp(out, "ABABABABAB", 10) == 0, "yaz0 unpacks a run");
    check(!art_yaz0(packed, sizeof(packed) - 1, out, sizeof(out)), "yaz0 refuses data that ends early");
    static const uint8_t before[] = {'Y', 'a', 'z', '0', 0, 0, 0, 10, 0, 0, 0, 0, 0, 0, 0, 0, 0x80, 'A', 0x80, 0x05};
    check(!art_yaz0(before, sizeof(before), out, sizeof(out)), "yaz0 refuses a copy from before the start");
    uint32_t seed = 1;
    for (int i = 0; i < 3000; i++) {
        size_t size = next_random(&seed) % 80, outSize = 1 + next_random(&seed) % 200;
        uint8_t *in = random_bytes(size, &seed), *to = malloc(outSize);
        if (size >= 4) memcpy(in, "Yaz0", 4);
        art_yaz0(in, size, to, outSize);
        free(in);
        free(to);
    }
    check(true, "yaz0 survives damaged data");
}

static void test_texels(void) {
    uint16_t palette[256] = {0, 0xF801};
    static const uint8_t rgba[] = {0x11, 0x22, 0x33, 0x44}, red[] = {0xF8, 0x01}, gray[] = {0x80, 0xFF}, one[] = {0x01};
    check(art_texel(ART_RGBA32, rgba, 4, 0, palette) == 0x44112233u, "rgba32");
    check(art_texel(ART_RGBA16, red, 2, 0, palette) == 0xFFFF0000u, "rgba16");
    check(art_texel(ART_IA16, gray, 2, 0, palette) == 0xFF808080u, "ia16");
    check(art_texel(ART_CI8, one, 1, 0, palette) == 0xFFFF0000u, "ci8");
    check(art_texel(ART_CI4, one, 1, 1, palette) == 0xFFFF0000u && art_texel(ART_CI4, one, 1, 0, palette) == 0, "ci4");
    bool clear = true;
    for (int f = 0; f < ART_FORMATS; f++) clear = clear && art_texel(f, rgba, 4, 1000, palette) >> 24 == 0;
    check(clear, "past the end of the data is clear");
    check(art_format("ia8") == ART_IA8 && art_format("nope") == -1, "format names");
}

static void test_frame(void) {
    uint32_t in[25]; /* a red border one pixel wide around green; sizes are smoothed, so look away from the seam */
    for (int i = 0; i < 25; i++) in[i] = i % 5 > 0 && i % 5 < 4 && i / 5 > 0 && i / 5 < 4 ? 0xFF00FF00u : 0xFFFF0000u;
    struct ArtFrame f = {20, 12, {1, 1, 1, 1}, {4, 3, 4, 3}};
    uint32_t* out = malloc(20 * 12 * 4);
    art_frame(in, 5, 5, &f, out);
    check(out[0] == 0xFFFF0000u && out[20 * 12 - 1] == 0xFFFF0000u && out[20 * 6 + 10] == 0xFF00FF00u, "a frame keeps its border and stretches its middle");
    free(out);
}

static void put16(uint8_t* p, int v) { p[0] = (uint8_t) (v >> 8); p[1] = (uint8_t) v; }

static void test_relief(void) {
    /* one flat square floor from (0, 0) to (100, 100) at height 0, material 1 */
    uint8_t* d = calloc(1, 64);
    static const int corners[4][2] = {{0, 0}, {0, 100}, {100, 100}, {100, 0}};
    for (int i = 0; i < 4; i++) { put16(d + i * 6, corners[i][0]); put16(d + i * 6 + 4, corners[i][1]); }
    static const int tris[2][3] = {{0, 1, 2}, {0, 2, 3}};
    for (int i = 0; i < 2; i++) {
        uint8_t* p = d + 24 + i * 16;
        for (int k = 0; k < 3; k++) put16(p + 2 + k * 2, tris[i][k]);
        put16(p + 10, 0x7FFF);
    }
    d[56 + 7] = 1;
    struct ArtRelief r = {.data = d, .size = 64, .verts = 0, .vertCount = 4, .polys = 24, .polyCount = 2, .types = 56,
        .x = -50, .z = -50, .unitsPerPixel = 10, .yMin = -1000, .yMax = 1000, .width = 20, .height = 20};
    r.colors[1][1] = 200;
    uint32_t out[400];
    check(art_relief_valid(&r) && art_relief(&r, out), "a floor is drawn");
    uint32_t mid = out[10 * 20 + 10];
    check(out[0] >> 24 == 0 && mid >> 24 == 255 && (mid >> 8 & 255) > 60 && (mid & 255) < 60, "in its place, in its material's colour");
    r.yMax = -1;
    art_relief(&r, out);
    check(out[10 * 20 + 10] >> 24 == 0, "a floor above the storey is left out");
    r.polyCount = 3;
    check(!art_relief_valid(&r), "data outside the file is refused");
    free(d);

    uint32_t seed = 7;
    int drawn = 0;
    for (int i = 0; i < 3000; i++) {
        size_t size = 200 + next_random(&seed) % 400;
        uint8_t* junk = random_bytes(size, &seed);
        struct ArtRelief j = {.data = junk, .size = size, .verts = next_random(&seed) % 100, .vertCount = next_random(&seed) % 40,
            .polys = next_random(&seed) % 100, .polyCount = next_random(&seed) % 20, .types = next_random(&seed) % (uint32_t) size,
            .water = next_random(&seed) % 100, .waterCount = next_random(&seed) % 6, .x = (float) (int) (next_random(&seed) % 60000) - 30000,
            .z = -20000, .unitsPerPixel = 1.f + (float) (next_random(&seed) % 2000), .yMin = -32000, .yMax = 32000,
            .width = 1 + (int) (next_random(&seed) % 60), .height = 1 + (int) (next_random(&seed) % 60)};
        for (uint32_t k = 0; k < j.polyCount && k < 20 && i % 2; k++) { /* half of them with vertex numbers in range */
            for (int v = 0; v < 3 && j.vertCount; v++) {
                size_t at = j.polys + k * 16 + 2 + (size_t) v * 2;
                if (at + 1 < size) put16(junk + at, (int) (next_random(&seed) % j.vertCount));
            }
        }
        if (art_relief_valid(&j)) {
            uint32_t* to = malloc((size_t) j.width * (size_t) j.height * 4);
            art_relief(&j, to);
            free(to);
            drawn++;
        }
        free(junk);
    }
    check(drawn > 100, "damaged areas are refused or drawn safely");
}

int main(void) {
    test_yaz0();
    test_texels();
    test_frame();
    test_relief();
    printf(failures ? "n64 art: %d FAILED\n" : "n64 art: all passed\n", failures);
    return failures != 0;
}
