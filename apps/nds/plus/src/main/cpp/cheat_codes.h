#ifndef PLUS_CHEAT_CODES_H
#define PLUS_CHEAT_CODES_H

#include <stdbool.h>
#include <stddef.h>

/*
 * Turns one RetroArch .cht code ("cheatN_code") into the lines mGBA's cheat parser reads.
 * RetroArch joins a cheat's lines with '+' (or spaces), and GBA codes can come with or
 * without the space between their halves, so each code is split into tokens first:
 *
 *   GBA: "XXXXXXXXYYYYYYYY" or "XXXXXXXX YYYYYYYY" -> "XXXXXXXX YYYYYYYY" (GameShark / Action Replay)
 *        "XXXXXXXXYYYY"     or "XXXXXXXX YYYY"     -> "XXXXXXXX YYYY"     (CodeBreaker)
 *        anything else (a VBA "address:value" line) is passed on as it is.
 *   GB:  each token as it is ("XXX-XXX-XXX" Game Genie, "01VVAAAA" GameShark, VBA lines).
 *
 * [emit] gets each line, NUL-terminated, in order; it returns false to stop. Returns
 * the number of lines emitted, or -1 when [emit] stopped early or a token is too long.
 */
typedef bool (*plus_cheat_emit)(void* user, const char* line);

int plus_cheat_split(const char* code, bool gba, plus_cheat_emit emit, void* user);

/**
 * Whether PCSX ReARMed takes [line] (one line from plus_cheat_split with gba true, which pairs the
 * PlayStation's "XXXXXXXX YYYY" halves the same way it pairs GBA CodeBreaker ones): see cheat_codes.c.
 */
bool plus_psx_cheat_valid(const char* line);

/** Whether melonDS takes [line] as an Action Replay DS line ("XXXXXXXX YYYYYYYY"); see cheat_codes.c. */
bool plus_nds_cheat_valid(const char* line);

#endif
