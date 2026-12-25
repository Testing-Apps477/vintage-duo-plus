// Desktop tests for the Plus rewind history (plus/src/main/cpp/rewind_buffer.c).
// Run under ASan/UBSan by run.sh.

#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "rewind_buffer.h"

static int failures = 0;
static int checks = 0;

#define CHECK(cond)                                                                 \
    do {                                                                            \
        checks++;                                                                   \
        if (!(cond)) {                                                              \
            failures++;                                                             \
            fprintf(stderr, "FAIL %s:%d: %s\n", __FILE__, __LINE__, #cond);         \
        }                                                                           \
    } while (0)

/* An odd size, so the last block is a short one. */
#define SIZE 1003

/* State number [n]: a few scattered bytes change per step, like a game frame. */
static void make_state(uint8_t* out, int n) {
    for (int i = 0; i < SIZE; ++i) out[i] = (uint8_t) (i * 7);
    for (int k = 0; k <= n; ++k) {
        out[(k * 37) % SIZE] = (uint8_t) (k + 1);
        out[SIZE - 1] = (uint8_t) k; /* the short tail block changes too */
    }
}

static void steps_back_through_every_point(void) {
    struct PlusRewindBuffer* b = plus_rewind_create(SIZE, 1 << 20, 64);
    uint8_t state[SIZE], out[SIZE], want[SIZE];
    CHECK(b != NULL);
    CHECK(plus_rewind_pop(b, out) == PLUS_REWIND_EMPTY);
    for (int n = 0; n < 10; ++n) {
        make_state(state, n);
        CHECK(plus_rewind_push(b, state));
    }
    CHECK(plus_rewind_points(b) == 10);
    for (int n = 9; n > 0; --n) {
        make_state(want, n);
        CHECK(plus_rewind_pop(b, out) == PLUS_REWIND_STEPPED);
        CHECK(memcmp(out, want, SIZE) == 0);
    }
    make_state(want, 0);
    CHECK(plus_rewind_pop(b, out) == PLUS_REWIND_OLDEST);
    CHECK(memcmp(out, want, SIZE) == 0);
    // Holding on keeps the oldest point.
    CHECK(plus_rewind_pop(b, out) == PLUS_REWIND_OLDEST);
    CHECK(memcmp(out, want, SIZE) == 0);
    plus_rewind_destroy(b);
}

static void records_again_after_stepping_back(void) {
    struct PlusRewindBuffer* b = plus_rewind_create(SIZE, 1 << 20, 64);
    uint8_t state[SIZE], out[SIZE], want[SIZE];
    for (int n = 0; n < 5; ++n) { make_state(state, n); plus_rewind_push(b, state); }
    plus_rewind_pop(b, out); // 4
    plus_rewind_pop(b, out); // 3, history now ends at 2
    make_state(state, 20);
    CHECK(plus_rewind_push(b, state));
    CHECK(plus_rewind_points(b) == 4);
    CHECK(plus_rewind_pop(b, out) == PLUS_REWIND_STEPPED);
    CHECK(memcmp(out, state, SIZE) == 0);
    make_state(want, 2);
    CHECK(plus_rewind_pop(b, out) == PLUS_REWIND_STEPPED);
    CHECK(memcmp(out, want, SIZE) == 0);
    plus_rewind_destroy(b);
}

static void drops_the_oldest_when_full(void) {
    // Entry limit.
    struct PlusRewindBuffer* b = plus_rewind_create(SIZE, 1 << 20, 4);
    uint8_t state[SIZE], out[SIZE], want[SIZE];
    for (int n = 0; n < 20; ++n) { make_state(state, n); CHECK(plus_rewind_push(b, state)); }
    CHECK(plus_rewind_points(b) == 5);
    for (int n = 19; n >= 15; --n) {
        make_state(want, n);
        CHECK(plus_rewind_pop(b, out) != PLUS_REWIND_EMPTY);
        CHECK(memcmp(out, want, SIZE) == 0);
    }
    plus_rewind_destroy(b);

    // Byte budget: the full state plus a few small deltas.
    b = plus_rewind_create(SIZE, SIZE + 200, 64);
    for (int n = 0; n < 30; ++n) { make_state(state, n); CHECK(plus_rewind_push(b, state)); }
    CHECK(plus_rewind_bytes(b) <= SIZE + 200);
    CHECK(plus_rewind_points(b) > 1 && plus_rewind_points(b) < 30);
    size_t points = plus_rewind_points(b);
    for (size_t i = 0; i < points; ++i) {
        make_state(want, 29 - (int) i);
        CHECK(plus_rewind_pop(b, out) != PLUS_REWIND_EMPTY);
        CHECK(memcmp(out, want, SIZE) == 0);
    }
    plus_rewind_destroy(b);
}

static void unchanged_frames_and_clear(void) {
    struct PlusRewindBuffer* b = plus_rewind_create(SIZE, 1 << 20, 64);
    uint8_t state[SIZE], out[SIZE];
    make_state(state, 3);
    for (int n = 0; n < 3; ++n) CHECK(plus_rewind_push(b, state));
    CHECK(plus_rewind_bytes(b) == SIZE); // identical frames cost no delta bytes
    CHECK(plus_rewind_pop(b, out) == PLUS_REWIND_STEPPED);
    CHECK(memcmp(out, state, SIZE) == 0);
    plus_rewind_clear(b);
    CHECK(plus_rewind_points(b) == 0);
    CHECK(plus_rewind_pop(b, out) == PLUS_REWIND_EMPTY);
    CHECK(plus_rewind_create(0, 100, 4) == NULL);
    plus_rewind_destroy(b);
}

static void goes_back_to_a_numbered_point(void) {
    struct PlusRewindBuffer* b = plus_rewind_create(SIZE, 1 << 20, 8);
    uint8_t state[SIZE], out[SIZE], want[SIZE];
    CHECK(plus_rewind_oldest(b) > plus_rewind_newest(b)); // nothing recorded
    CHECK(!plus_rewind_seek(b, 0, out));
    for (int n = 1; n <= 20; ++n) {
        make_state(state, n);
        CHECK(plus_rewind_push(b, state));
        CHECK(plus_rewind_newest(b) == n);
    }
    CHECK(plus_rewind_oldest(b) == 12);
    CHECK(!plus_rewind_seek(b, 11, out)); // dropped long ago
    CHECK(!plus_rewind_seek(b, 21, out));
    CHECK(plus_rewind_newest(b) == 20);   // a refused one changes nothing
    make_state(want, 20);
    CHECK(plus_rewind_seek(b, 20, out));
    CHECK(memcmp(out, want, SIZE) == 0);
    make_state(want, 15);
    CHECK(plus_rewind_seek(b, 15, out));
    CHECK(memcmp(out, want, SIZE) == 0);
    CHECK(plus_rewind_newest(b) == 15);
    CHECK(plus_rewind_seek(b, 15, out));  // still there to go back to again
    CHECK(memcmp(out, want, SIZE) == 0);
    make_state(state, 40);                // played on from there
    CHECK(plus_rewind_push(b, state));
    CHECK(plus_rewind_newest(b) == 16);
    CHECK(plus_rewind_seek(b, 16, out));
    CHECK(memcmp(out, state, SIZE) == 0);
    make_state(want, 12);
    CHECK(plus_rewind_seek(b, 12, out));
    CHECK(memcmp(out, want, SIZE) == 0);
    CHECK(plus_rewind_points(b) == 1);
    plus_rewind_clear(b);
    CHECK(plus_rewind_oldest(b) > plus_rewind_newest(b));
    CHECK(plus_rewind_push(b, state));
    CHECK(plus_rewind_newest(b) == 13);   // a cleared history doesn't start its numbers again
    plus_rewind_destroy(b);
}

int main(void) {
    goes_back_to_a_numbered_point();
    steps_back_through_every_point();
    records_again_after_stepping_back();
    drops_the_oldest_when_full();
    unchanged_frames_and_clear();
    printf("rewind_harness: %d checks, %d failures\n", checks, failures);
    return failures ? 1 : 0;
}
