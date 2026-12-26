#ifndef PLUS_CHEAT_CODES_H
#define PLUS_CHEAT_CODES_H

#include <stdbool.h>
#include <stddef.h>

/*
 * Writes one cheat as the lines PPSSPP's cheat file holds, each ending in a newline, into [out] ([size] bytes with the
 * NUL). PSP cheats are CWCheat codes: pairs of 32-bit hexadecimal numbers, "_L 0x20123456 0x0000270F". RetroArch's
 * .cht files join them with '+', and codes copied from elsewhere come with or without the "_L" and the "0x", on
 * lines of their own or not; "_M" lines (PSPAR codes) are kept as they are. The codes of one cheat are all of one kind.
 *
 * Returns the number of lines, or 0 when [code] isn't such a cheat (or doesn't fit).
 */
int plus_psp_cheat_lines(const char* code, char* out, size_t size);

#endif
