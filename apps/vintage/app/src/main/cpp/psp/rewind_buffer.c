#include "rewind_buffer.h"

#include <stdint.h>
#include <stdlib.h>
#include <string.h>

/* A delta is a list of runs: u32 offset, u32 length, then [length] bytes of XOR. */
#define BLOCK 16
#define RUN_HEADER 8

struct Delta {
    uint8_t* data;
    size_t size;
};

struct PlusRewindBuffer {
    size_t stateSize;
    size_t capacity;
    size_t maxEntries;
    uint8_t* newest;  /* the newest point, in full */
    bool hasNewest;
    uint8_t* scratch; /* where a delta is built before it is copied out at its own size */
    struct Delta* ring;
    size_t first;     /* index of the oldest delta */
    size_t count;     /* deltas held */
    size_t used;      /* bytes of every delta */
    int64_t newestNo; /* the newest point's number (see plus_rewind_newest); deltas lead to the ones before it */
};

struct PlusRewindBuffer* plus_rewind_create(size_t stateSize, size_t capacityBytes, size_t maxEntries) {
    if (!stateSize || !maxEntries) return NULL;
    struct PlusRewindBuffer* b = calloc(1, sizeof(*b));
    if (!b) return NULL;
    b->stateSize = stateSize;
    b->capacity = capacityBytes;
    b->maxEntries = maxEntries;
    b->newest = malloc(stateSize);
    /* Worst case: every block changed, one run each. */
    b->scratch = malloc(stateSize + (stateSize / BLOCK + 1) * RUN_HEADER);
    b->ring = calloc(maxEntries, sizeof(struct Delta));
    if (!b->newest || !b->scratch || !b->ring) {
        plus_rewind_destroy(b);
        return NULL;
    }
    return b;
}

static void drop_oldest(struct PlusRewindBuffer* b) {
    struct Delta* d = &b->ring[b->first];
    free(d->data);
    b->used -= d->size;
    d->data = NULL;
    d->size = 0;
    b->first = (b->first + 1) % b->maxEntries;
    --b->count;
}

void plus_rewind_clear(struct PlusRewindBuffer* b) {
    if (!b) return;
    while (b->count) drop_oldest(b);
    b->first = 0;
    b->hasNewest = false;
}

void plus_rewind_destroy(struct PlusRewindBuffer* b) {
    if (!b) return;
    if (b->ring) plus_rewind_clear(b);
    free(b->ring);
    free(b->scratch);
    free(b->newest);
    free(b);
}

static void put_u32(uint8_t* at, uint32_t value) { memcpy(at, &value, 4); }
static uint32_t get_u32(const uint8_t* at) { uint32_t value; memcpy(&value, at, 4); return value; }

/* XOR of [older] and [newer] as runs of changed blocks, into scratch; returns its size. */
static size_t encode(struct PlusRewindBuffer* b, const uint8_t* older, const uint8_t* newer) {
    uint8_t* out = b->scratch;
    size_t size = 0;
    size_t run = 0;       /* where the open run's header is */
    bool open = false;
    for (size_t off = 0; off < b->stateSize; off += BLOCK) {
        size_t len = b->stateSize - off < BLOCK ? b->stateSize - off : BLOCK;
        if (!memcmp(older + off, newer + off, len)) {
            open = false;
            continue;
        }
        if (!open) {
            run = size;
            put_u32(out + run, (uint32_t) off);
            put_u32(out + run + 4, 0);
            size += RUN_HEADER;
            open = true;
        }
        for (size_t i = 0; i < len; ++i) out[size + i] = older[off + i] ^ newer[off + i];
        size += len;
        put_u32(out + run + 4, get_u32(out + run + 4) + (uint32_t) len);
    }
    return size;
}

static void apply(uint8_t* state, size_t stateSize, const struct Delta* d) {
    size_t at = 0;
    while (at + RUN_HEADER <= d->size) {
        size_t off = get_u32(d->data + at);
        size_t len = get_u32(d->data + at + 4);
        at += RUN_HEADER;
        if (off > stateSize || len > stateSize - off || len > d->size - at) return;
        const uint8_t* x = d->data + at;
        for (size_t i = 0; i < len; ++i) state[off + i] ^= x[i];
        at += len;
    }
}

bool plus_rewind_push(struct PlusRewindBuffer* b, const void* state) {
    if (!b || !state) return false;
    ++b->newestNo; /* also when recording fails: a number is never used for two different states */
    if (!b->hasNewest) {
        memcpy(b->newest, state, b->stateSize);
        b->hasNewest = true;
        return true;
    }
    size_t size = encode(b, b->newest, state);
    uint8_t* data = NULL;
    if (size) {
        data = malloc(size);
        if (!data) {
            plus_rewind_clear(b);
            return false;
        }
        memcpy(data, b->scratch, size);
    }
    while (b->count && (b->count >= b->maxEntries || b->stateSize + b->used + size > b->capacity)) drop_oldest(b);
    struct Delta* d = &b->ring[(b->first + b->count) % b->maxEntries];
    d->data = data;
    d->size = size;
    b->used += size;
    ++b->count;
    memcpy(b->newest, state, b->stateSize);
    return true;
}

/* Makes the point before the newest one the newest. Only with a delta to apply. */
static void step_back(struct PlusRewindBuffer* b) {
    size_t last = (b->first + b->count - 1) % b->maxEntries;
    struct Delta* d = &b->ring[last];
    apply(b->newest, b->stateSize, d);
    free(d->data);
    b->used -= d->size;
    d->data = NULL;
    d->size = 0;
    --b->count;
    --b->newestNo;
}

int plus_rewind_pop(struct PlusRewindBuffer* b, void* out) {
    if (!b || !out || !b->hasNewest) return PLUS_REWIND_EMPTY;
    memcpy(out, b->newest, b->stateSize);
    if (!b->count) return PLUS_REWIND_OLDEST;
    step_back(b);
    return PLUS_REWIND_STEPPED;
}

int64_t plus_rewind_newest(const struct PlusRewindBuffer* b) {
    return b ? b->newestNo : 0;
}

int64_t plus_rewind_oldest(const struct PlusRewindBuffer* b) {
    if (!b) return 1;
    return b->hasNewest ? b->newestNo - (int64_t) b->count : b->newestNo + 1;
}

bool plus_rewind_seek(struct PlusRewindBuffer* b, int64_t point, void* out) {
    if (!b || !out || !b->hasNewest || point > b->newestNo || point < plus_rewind_oldest(b)) return false;
    while (b->newestNo > point) step_back(b);
    memcpy(out, b->newest, b->stateSize);
    return true;
}

size_t plus_rewind_points(const struct PlusRewindBuffer* b) {
    return b && b->hasNewest ? b->count + 1 : 0;
}

size_t plus_rewind_bytes(const struct PlusRewindBuffer* b) {
    return b && b->hasNewest ? b->stateSize + b->used : 0;
}
