#include "hfr.h"

/*
 * The patch's function that changes the setting (MIPS; a0 is the new one):
 *
 *   setting = mode; uncapped = mode == 3; rate = mode == 3 ? 2 : mode; last = -1;
 *
 * Each variable is a "lui at, high" and a "sw reg, low(at)". Their addresses differ between the patch's builds, so
 * they are read out of the code; the rest has to match.
 */
#define ANY 0xFFFF0000u /* the low half is an address's: skipped */
#define ALL 0xFFFFFFFFu
static const struct { uint32_t code, mask; } SETTER[] = {
    {0x38820003, ALL}, /* xori  v0, a0, 3 */
    {0x3C010000, ANY}, /* lui   at, setting */
    {0x2C420001, ALL}, /* sltiu v0, v0, 1 */
    {0x10400005, ALL}, /* beqz  v0, +5 */
    {0xAC240000, ANY}, /* sw    a0, setting(at) */
    {0x240E0002, ALL}, /* li    t6, 2 */
    {0x3C010000, ANY}, /* lui   at, rate */
    {0x10000003, ALL}, /* b     +3 */
    {0xAC2E0000, ANY}, /* sw    t6, rate(at) */
    {0x3C010000, ANY}, /* lui   at, rate */
    {0xAC240000, ANY}, /* sw    a0, rate(at) */
    {0x3C010000, ANY}, /* lui   at, uncapped */
    {0xAC220000, ANY}, /* sw    v0, uncapped(at) */
    {0x3C010000, ANY}, /* lui   at, last */
    {0x240FFFFF, ALL}, /* li    t7, -1 */
    {0xAC2F0000, ANY}, /* sw    t7, last(at) */
    {0x03E00008, ALL}, /* jr    ra */
};
#define SETTER_WORDS (sizeof(SETTER) / sizeof(SETTER[0]))

struct Variables {
    size_t setting, rate, uncapped, last; /* as indexes into RDRAM's words */
};

/* The word a "lui" and the "sw" after it name; false outside RDRAM. */
static bool address(uint32_t lui, uint32_t sw, size_t words, size_t* index) {
    uint32_t at = ((lui & 0xFFFFu) << 16) + (uint32_t) (int32_t) (int16_t) (sw & 0xFFFFu);
    if ((at & 0xE0000003u) != 0x80000000u) return false;
    *index = (at & 0x1FFFFFFFu) / 4;
    return *index < words;
}

/* About a millisecond: only done when the setting is asked for or changed, not every frame. */
static bool find(const uint32_t* ram, size_t bytes, struct Variables* v) {
    size_t words = bytes / 4;
    for (size_t i = 0; ram && i + SETTER_WORDS <= words; i++) {
        size_t n = 0;
        while (n < SETTER_WORDS && (ram[i + n] & SETTER[n].mask) == SETTER[n].code) n++;
        if (n < SETTER_WORDS) continue;
        const uint32_t* f = ram + i;
        if (address(f[1], f[4], words, &v->setting) && address(f[6], f[8], words, &v->rate) &&
            address(f[11], f[12], words, &v->uncapped) && address(f[13], f[15], words, &v->last) &&
            ram[v->setting] <= HFR_VARIABLE) {
            return true;
        }
    }
    return false;
}

int hfr_mode(const uint32_t* ram, size_t bytes) {
    struct Variables v;
    return find(ram, bytes, &v) ? (int) ram[v.setting] : HFR_NONE;
}

bool hfr_set_mode(uint32_t* ram, size_t bytes, int mode) {
    struct Variables v;
    if (mode < HFR_STANDARD || mode > HFR_VARIABLE || !find(ram, bytes, &v)) return false;
    ram[v.setting] = (uint32_t) mode;
    ram[v.rate] = mode == HFR_VARIABLE ? HFR_SMOOTHED : (uint32_t) mode;
    ram[v.uncapped] = mode == HFR_VARIABLE;
    ram[v.last] = 0xFFFFFFFFu;
    return true;
}
