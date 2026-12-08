#ifndef PLUS_REWIND_BUFFER_H
#define PLUS_REWIND_BUFFER_H

#include <stdbool.h>
#include <stddef.h>

/*
 * The rewind history: the newest save state in full, and before it a chain of
 * deltas, each one the XOR of a state with the one recorded before it. Only the
 * 16-byte blocks that changed are kept, so one entry is usually a few kilobytes.
 * Stepping back XORs the newest delta into the full state. When the history
 * outgrows its byte budget (or its entry limit) the oldest deltas are dropped.
 * Pure C with no core: the JNI side feeds it raw core states.
 */
struct PlusRewindBuffer;

/* NULL when [stateSize] is 0 or memory runs out. [capacityBytes] counts the full state and every delta. */
struct PlusRewindBuffer* plus_rewind_create(size_t stateSize, size_t capacityBytes, size_t maxEntries);
void plus_rewind_destroy(struct PlusRewindBuffer* buffer);

/* Forgets the whole history; the next push starts it again. */
void plus_rewind_clear(struct PlusRewindBuffer* buffer);

/* Records [state] ([stateSize] bytes) as the newest point. False when memory ran out (the history is then cleared). */
bool plus_rewind_push(struct PlusRewindBuffer* buffer, const void* state);

#define PLUS_REWIND_EMPTY 0   /* nothing recorded: [out] is untouched */
#define PLUS_REWIND_OLDEST 1  /* [out] is the oldest point, which stays (holding on keeps showing it) */
#define PLUS_REWIND_STEPPED 2 /* [out] is the newest point, which is then dropped from the history */

/* Copies the newest recorded state into [out] and steps the history back one point (see the results above). */
int plus_rewind_pop(struct PlusRewindBuffer* buffer, void* out);

/* Points that can still be stepped back to (the newest one included); 0 when empty. */
size_t plus_rewind_points(const struct PlusRewindBuffer* buffer);

/* Bytes held now: the full state plus every delta. */
size_t plus_rewind_bytes(const struct PlusRewindBuffer* buffer);

#endif
