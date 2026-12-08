// Desktop tests for splitting RetroArch .cht codes into core cheat lines
// (plus/src/main/cpp/cheat_codes.c). Run under ASan/UBSan by run.sh.

#include <stdio.h>
#include <string.h>

#include "cheat_codes.h"

static int failures = 0;
static int checks = 0;

struct collected {
    char text[512];
    int stopAfter; /* 0: never */
    int count;
};

static bool collect(void* user, const char* line) {
    struct collected* c = user;
    if (c->text[0]) strncat(c->text, "|", sizeof(c->text) - strlen(c->text) - 1);
    strncat(c->text, line, sizeof(c->text) - strlen(c->text) - 1);
    ++c->count;
    return c->stopAfter == 0 || c->count < c->stopAfter;
}

static void expect(const char* code, int gba, const char* want, int wantCount) {
    struct collected c = { "", 0, 0 };
    int n = plus_cheat_split(code, gba, collect, &c);
    checks++;
    if (n != wantCount || strcmp(c.text, want) != 0) {
        failures++;
        fprintf(stderr, "FAIL split(\"%s\", %s): got %d \"%s\", want %d \"%s\"\n",
            code ? code : "(null)", gba ? "gba" : "gb", n, c.text, wantCount, want);
    }
}

int main(void) {
    // GBA: GameShark / Action Replay halves, joined or apart, several lines with '+'.
    expect("82025D84+0063", 1, "82025D84 0063", 1);
    expect("3202BE1C 00000063", 1, "3202BE1C 00000063", 1);
    expect("3202BE1C00000063", 1, "3202BE1C 00000063", 1);
    expect("A2B4D1A1+4F2E9E33+C4A6BE7E+0C7D4E55", 1, "A2B4D1A1 4F2E9E33|C4A6BE7E 0C7D4E55", 2);
    // CodeBreaker, 12 digits joined.
    expect("82025D840063+3202BE1C0063", 1, "82025D84 0063|3202BE1C 0063", 2);
    // Spaces and newlines as separators, mixed case.
    expect("  a2b4d1a1   4f2e9e33  ", 1, "a2b4d1a1 4f2e9e33", 1);
    // A lone half is handed on so mGBA can refuse it; VBA lines go through as they are.
    expect("12345678", 1, "12345678", 1);
    expect("02000000:FF", 1, "02000000:FF", 1);
    expect("12345678+02000000:FF", 1, "12345678|02000000:FF", 2);
    // GB: each token as it is.
    expect("01FF34C1+00A-17B-C49", 0, "01FF34C1|00A-17B-C49", 2);
    // Nothing to add.
    expect("", 1, "", 0);
    expect(" + + ", 1, "", 0);
    expect(NULL, 1, "", 0);
    // Too long a token is refused rather than cut.
    char longCode[200];
    memset(longCode, 'A', sizeof(longCode) - 1);
    longCode[sizeof(longCode) - 1] = '\0';
    expect(longCode, 1, "", -1);
    // The callback can stop early.
    {
        struct collected c = { "", 1, 0 };
        int n = plus_cheat_split("11111111 22222222+33333333 44444444", 1, collect, &c);
        checks++;
        if (n != -1 || c.count != 1) { failures++; fprintf(stderr, "FAIL early stop: %d %d\n", n, c.count); }
    }

    // PlayStation lines, as PCSX ReARMed reads them.
    {
        static const char* good[] = { "8009C6E4 0064", "D0098E54 03E7", "800a0000 ffff" };
        static const char* bad[] = { "", "8009C6E4", "8009C6E4 00640", "8009C6E40064", "ZZZZZZZZ 0000", "8009C6E4:0064" };
        for (size_t i = 0; i < sizeof(good) / sizeof(good[0]); i++) {
            checks++;
            if (!plus_psx_cheat_valid(good[i])) { failures++; fprintf(stderr, "FAIL psx valid \"%s\"\n", good[i]); }
        }
        for (size_t i = 0; i < sizeof(bad) / sizeof(bad[0]); i++) {
            checks++;
            if (plus_psx_cheat_valid(bad[i])) { failures++; fprintf(stderr, "FAIL psx invalid \"%s\"\n", bad[i]); }
        }
        expect("8009C6E4 0064+80098E56 0000", 1, "8009C6E4 0064|80098E56 0000", 2);
        expect("8009C6E40064", 1, "8009C6E4 0064", 1);
    }

    // DS Action Replay lines, as melonDS reads them: two 8-digit hex words.
    {
        static const char* good[] = { "94000130 FCFF0000", "021C3A44 000003E7", "d2000000 00000000" };
        static const char* bad[] = { "", "94000130", "94000130 FCFF000", "94000130FCFF0000", "9400013G FCFF0000", "8009C6E4 0064" };
        for (size_t i = 0; i < sizeof(good) / sizeof(good[0]); i++) {
            checks++;
            if (!plus_nds_cheat_valid(good[i])) { failures++; fprintf(stderr, "FAIL nds valid \"%s\"\n", good[i]); }
        }
        for (size_t i = 0; i < sizeof(bad) / sizeof(bad[0]); i++) {
            checks++;
            if (plus_nds_cheat_valid(bad[i])) { failures++; fprintf(stderr, "FAIL nds invalid \"%s\"\n", bad[i]); }
        }
    }

    if (failures) {
        fprintf(stderr, "cheat_codes_harness: %d of %d checks failed\n", failures, checks);
        return 1;
    }
    printf("cheat_codes_harness: %d checks passed\n", checks);
    return 0;
}
