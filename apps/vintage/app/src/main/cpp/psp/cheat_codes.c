#include "cheat_codes.h"

#include <ctype.h>
#include <stdio.h>
#include <string.h>

static bool is_separator(char c) {
    return c == '+' || isspace((unsigned char) c);
}

/* A hexadecimal number of up to 8 digits, with or without "0x". */
static bool read_number(const char* s, size_t n, unsigned* value) {
    if (n > 2 && s[0] == '0' && (s[1] == 'x' || s[1] == 'X')) {
        s += 2;
        n -= 2;
    }
    if (n < 1 || n > 8) return false;
    unsigned v = 0;
    for (size_t i = 0; i < n; ++i) {
        if (!isxdigit((unsigned char) s[i])) return false;
        int c = tolower((unsigned char) s[i]);
        v = v << 4 | (unsigned) (c <= '9' ? c - '0' : c - 'a' + 10);
    }
    *value = v;
    return true;
}

int plus_psp_cheat_lines(const char* code, char* out, size_t size) {
    if (!size) return 0;
    out[0] = '\0';
    if (!code) return 0;
    char kind = 0;        /* 'L' or 'M', once a line said which */
    bool half = false;    /* [first] waits for the line's second number */
    unsigned first = 0;
    int lines = 0;
    size_t used = 0;
    const char* p = code;
    for (;;) {
        while (*p && is_separator(*p)) ++p;
        size_t n = 0;
        while (p[n] && !is_separator(p[n])) ++n;
        if (n == 0) break;
        if (p[0] == '_') {
            char k = (char) toupper((unsigned char) p[1]);
            if (n != 2 || (k != 'L' && k != 'M') || half || (kind && k != kind)) return 0;
            kind = k;
        } else {
            unsigned value;
            if (!read_number(p, n, &value)) return 0;
            if (half) {
                int wrote = snprintf(out + used, size - used, "_%c 0x%08X 0x%08X\n", kind ? kind : 'L', first, value);
                if (wrote < 0 || (size_t) wrote >= size - used) return 0;
                used += (size_t) wrote;
                ++lines;
            } else {
                first = value;
            }
            half = !half;
        }
        p += n;
    }
    return half ? 0 : lines;
}
