#include "ocarina_fps.h"

#include <stdbool.h>

/*
 * Addresses are the USA 1.0 release's. Names are the ones of the decompilation, https://github.com/zeldaret/oot
 */
#define SAVE 0x8011A5D0u           /* gSaveContext */
#define PLAY 0x801C84A0u           /* the running PlayState, while its main is PLAY_MAIN */
#define PLAY_MAIN 0x8009CAC8u
#define UPDATE_RATE 0x801C6FA0u    /* R_UPDATE_RATE: screen refreshes per step, 3 as made */
#define TIME_SPEED 0x800F1650u     /* gTimeSpeed: what a step adds to the time of day, 10 outdoors */

/*
 * Actor_UpdateVelocityXZGravity, for everything that falls or is thrown. "lwc1 f18, gravity(a1)" becomes a jump to
 * HOOK, which multiplies it by how long a step is now. The jump is one word and the word after it still runs, so the
 * game can be anywhere in the function when it changes.
 */
#define GRAVITY_SITE 0x800211DCu
#define GRAVITY_CODE 0xC4B2006Cu   /* lwc1 f18, 0x6C(a1) */
#define HOOK 0x807FF000u           /* the Expansion Pak's end, which this game never uses */
#define SCALE (HOOK + 0x20)
#define JUMP(to) (0x08000000u | (((to) & 0x0FFFFFFFu) >> 2))

static const uint32_t HOOK_CODE[] = {
    GRAVITY_CODE,
    0x3C010000u | ((SCALE + 0x8000u) >> 16),  /* lui   at, SCALE */
    0xC42A0000u | (SCALE & 0xFFFFu),          /* lwc1  f10, SCALE(at) */
    JUMP(GRAVITY_SITE + 8),
    0x460A9482u,                              /* mul.s f18, f18, f10 */
};
#define HOOK_WORDS (sizeof(HOOK_CODE) / sizeof(HOOK_CODE[0]))

/* The code around the site, to know the game by. */
static const uint32_t BEFORE[] = {0x8FA50018u, 0xC4B00060u};
static const uint32_t AFTER[] = {0xC4A80068u, 0xC4A20070u, 0x46128100u, 0x46080282u};

#define ONE 0x3F800000u /* 1.0f */

static uint32_t get32(const uint32_t* ram, uint32_t at) { return ram[(at & 0x7FFFFFu) / 4]; }
static void put32(uint32_t* ram, uint32_t at, uint32_t value) { ram[(at & 0x7FFFFFu) / 4] = value; }
static uint32_t get16(const uint32_t* ram, uint32_t at) { return get32(ram, at) >> ((~at & 2u) * 8) & 0xFFFFu; }
static uint32_t get8(const uint32_t* ram, uint32_t at) { return get32(ram, at) >> ((~at & 3u) * 8) & 0xFFu; }

static void put16(uint32_t* ram, uint32_t at, uint32_t value) {
    unsigned shift = (~at & 2u) * 8;
    put32(ram, at, (get32(ram, at) & ~(0xFFFFu << shift)) | value << shift);
}

static bool same(const uint32_t* ram, uint32_t at, const uint32_t* code, size_t words) {
    for (size_t i = 0; i < words; i++) {
        if (get32(ram, at + 4 * (uint32_t) i) != code[i]) return false;
    }
    return true;
}

static bool is_ocarina(const uint32_t* ram) {
    uint32_t site = get32(ram, GRAVITY_SITE);
    return (site == GRAVITY_CODE || site == JUMP(HOOK)) && same(ram, GRAVITY_SITE - 8, BEFORE, 2) &&
           same(ram, GRAVITY_SITE + 4, AFTER, 4);
}

static bool hooked(const uint32_t* ram) {
    return get32(ram, GRAVITY_SITE) == JUMP(HOOK) && same(ram, HOOK, HOOK_CODE, HOOK_WORDS);
}

/* False when something else, like another mod, uses that memory. */
static bool hook(uint32_t* ram, ocarina_code_changed changed) {
    if (!same(ram, HOOK, HOOK_CODE, HOOK_WORDS)) {
        for (uint32_t at = HOOK; at <= SCALE; at += 4) {
            if (get32(ram, at)) return false;
        }
        for (uint32_t i = 0; i < HOOK_WORDS; i++) put32(ram, HOOK + 4 * i, HOOK_CODE[i]);
        changed(HOOK, sizeof(HOOK_CODE));
    }
    put32(ram, SCALE, ONE);
    put32(ram, GRAVITY_SITE, JUMP(HOOK));
    changed(GRAVITY_SITE, 4);
    return true;
}

static bool paused(const uint32_t* ram) { return get16(ram, PLAY + 0x10760 + 0x1D4) != 0; }

/* Whether Link is just walking about: no part of the game is running that counts steps where it matters. */
static bool can_be_fast(const uint32_t* ram) {
    if (get32(ram, PLAY + 0x4) != PLAY_MAIN) return false;
    if (get32(ram, SAVE + 0x135C) != 0) return false;              /* the title screen */
    if (get32(ram, SAVE + 0x8) >= 0xFFF0) return false;            /* a cutscene's version of a place */
    if (get16(ram, SAVE + 0x13CE) || get16(ram, SAVE + 0x13D2)) return false; /* a countdown or a race's clock */
    if (get16(ram, SAVE + 0x1404)) return false;                   /* a minigame */
    if (get8(ram, PLAY + 0x11E5C) || get8(ram, PLAY + 0x11E5D)) return false; /* shooting gallery, bombchu bowling */
    if (paused(ram)) return false;
    if (get8(ram, PLAY + 0x11E15) || get8(ram, PLAY + 0x1241B)) return false; /* going to another place */
    if (get8(ram, PLAY + 0x1D6C)) return false;                    /* a cutscene */
    if (get8(ram, PLAY + 0x20D8 + 0xE304)) return false;           /* text on screen, the ocarina too */

    const uint32_t actors = PLAY + 0x1C30; /* per kind: how many, and the first */
    if (get32(ram, actors + 3 * 8)) return false;                  /* bombs, for their fuses */
    if (get32(ram, actors + 9 * 8)) return false;                  /* a boss */

    uint32_t link = get32(ram, actors + 2 * 8 + 4);
    if ((link & 0xFF800003u) != 0x80000000u || (link & 0x7FFFFFu) > 0x7FE000u) return false;
    if (get8(ram, link + 0x434)) return false;                     /* acting in a scene */
    uint32_t item = get8(ram, link + 0x141);                       /* in his hand: */
    if (item == 0x02 || item == 0x06 || item == 0x10 || item == 0x11) return false; /* rod, stick, hook- or longshot */
    const uint32_t state1 = 1u << 0 | 1u << 7 | 1u << 29 |         /* going through a door, dead, not in control */
                            1u << 4 |                              /* targeting an enemy */
                            1u << 6 | 1u << 10 |                   /* talking, getting an item */
                            1u << 23 | 1u << 27 |                  /* riding, swimming */
                            1u << 24 | 1u << 25;                   /* the boomerang */
    const uint32_t state2 = 1u << 18 | 1u << 27;                   /* crawling, the ocarina */
    return !(get32(ram, link + 0x66C) & state1) && !(get32(ram, link + 0x670) & state2);
}

int ocarina_fps(uint32_t* ram, size_t bytes, int fps, ocarina_code_changed changed) {
    if (!ram || bytes < 0x800000 || !is_ocarina(ram)) return OCARINA_NONE;
    uint32_t want = fps == 60 ? 1 : fps == 30 ? 2 : 3;
    bool on = hooked(ram);
    if (!on && want == 3) return 20;

    /* The scale says whether the game was left fast, and how much. */
    uint32_t scale = on ? get32(ram, SCALE) : ONE;
    uint32_t left = scale == ONE ? 3 : scale == 0x3EAAAAABu ? 1 : 2;
    uint32_t now = want != 3 && can_be_fast(ram) ? want : 3;
    uint32_t rate = get16(ram, UPDATE_RATE);

    if (now != 3 && !on) {
        if (!hook(ram, changed)) return 20;
        on = true;
    }
    if (now != 3 && left == 3 && rate != 3) now = 3; /* the game itself has it at something else for now */
    if (now != 3) {
        if (rate != now) put16(ram, UPDATE_RATE, now);
        put32(ram, SCALE, now == 1 ? 0x3EAAAAABu : 0x3F2AAAABu); /* 1/3, 2/3 */
        /* Only the usual speed: the Sun's Song has its own, and most places have none. */
        uint32_t time = get16(ram, TIME_SPEED), slower = now == 1 ? 3 : 7;
        if (time != slower && (time == 10 || time == 3 || time == 7)) put16(ram, TIME_SPEED, slower);
        return now == 1 ? 60 : 30;
    }
    if (left != 3) {
        /* The pause menu has a rate of its own, and puts back 3 when it closes. */
        if (rate == left && !paused(ram)) put16(ram, UPDATE_RATE, 3);
        uint32_t time = get16(ram, TIME_SPEED);
        if (time == 3 || time == 7) put16(ram, TIME_SPEED, 10);
        put32(ram, SCALE, ONE);
    }
    if (on && want == 3) {
        put32(ram, GRAVITY_SITE, GRAVITY_CODE);
        changed(GRAVITY_SITE, 4);
    }
    return 20;
}
