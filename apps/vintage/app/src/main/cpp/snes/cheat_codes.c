#include "cheat_codes.h"

#include <ctype.h>
#include <stdio.h>
#include <string.h>

/* Longer than any one code line; longer tokens are refused rather than cut. */
#define MAX_TOKEN 63

static bool is_separator(char c) {
    return c == '+' || isspace((unsigned char) c);
}

static bool all_hex(const char* s, size_t n) {
    for (size_t i = 0; i < n; ++i) {
        if (!isxdigit((unsigned char) s[i])) return false;
    }
    return true;
}

/* Copies the next token of [*cursor] into [out]; 0 at the end, -1 when one is too long. */
static int next_token(const char** cursor, char out[MAX_TOKEN + 1]) {
    const char* p = *cursor;
    while (*p && is_separator(*p)) ++p;
    size_t n = 0;
    while (p[n] && !is_separator(p[n])) ++n;
    *cursor = p + n;
    if (n == 0) return 0;
    if (n > MAX_TOKEN) return -1;
    memcpy(out, p, n);
    out[n] = '\0';
    return (int) n;
}

int plus_cheat_split(const char* code, bool gba, plus_cheat_emit emit, void* user) {
    if (!code) return 0;
    char token[MAX_TOKEN + 1];
    char pending[MAX_TOKEN + 1]; /* a GBA 8-digit half waiting for its second half */
    char line[MAX_TOKEN * 2 + 2];
    bool havePending = false;
    int emitted = 0;
    const char* cursor = code;

#define EMIT(text) do { if (!emit(user, (text))) return -1; ++emitted; } while (0)

    for (;;) {
        int n = next_token(&cursor, token);
        if (n < 0) return -1;
        if (n == 0) break;
        if (!gba) {
            EMIT(token);
            continue;
        }
        bool hex = all_hex(token, (size_t) n);
        if (havePending) {
            havePending = false;
            if (hex && (n == 8 || n == 4)) {
                snprintf(line, sizeof(line), "%s %s", pending, token);
                EMIT(line);
                continue;
            }
            EMIT(pending); /* a lone half: let the parser say no */
        }
        if (hex && n == 16) {
            snprintf(line, sizeof(line), "%.8s %.8s", token, token + 8);
            EMIT(line);
        } else if (hex && n == 12) {
            snprintf(line, sizeof(line), "%.8s %.4s", token, token + 8);
            EMIT(line);
        } else if (hex && n == 8) {
            memcpy(pending, token, 9);
            havePending = true;
        } else {
            EMIT(token);
        }
    }
    if (havePending) EMIT(pending);
#undef EMIT
    return emitted;
}

/*
 * One SNES code line as snes9x reads it (S9xTextToCheat): a Game Genie code "XXXX-XXXX",
 * a Pro Action Replay code "AAAAAAVV", or a raw "address:value" / "address=value" /
 * "address=compare?value" / "address/value" / "address/compare/value" line. Like snes9x,
 * a line whose address comes out 0 is refused.
 */
bool plus_snes_cheat_valid(const char* line) {
    if (!line) return false;
    size_t n = strlen(line);
    if (n == 9 && line[4] == '-' && all_hex(line, 4) && all_hex(line + 5, 4)) return true; /* Game Genie */
    if (n == 8 && all_hex(line, 8)) return true;                                           /* Pro Action Replay */
    unsigned address = 0, a = 0, b = 0;
    char extra;
    if (sscanf(line, "%x = %x ? %x%c", &address, &a, &b, &extra) == 3 ||
        sscanf(line, "%x = %x%c", &address, &a, &extra) == 2 ||
        sscanf(line, "%x / %x / %x%c", &address, &a, &b, &extra) == 3 ||
        sscanf(line, "%x : %x%c", &address, &a, &extra) == 2 ||
        sscanf(line, "%x / %x%c", &address, &a, &extra) == 2) {
        return address != 0;
    }
    return false;
}
