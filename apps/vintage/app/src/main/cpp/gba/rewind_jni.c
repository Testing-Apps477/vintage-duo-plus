#include <jni.h>
#include <stdlib.h>

#include <mgba/core/core.h>

#include "rewind_buffer.h"

/* The running core, from core.c; NULL when no game is loaded. */
extern struct mCore* gbaduo_active_core(void);

/* About 18 minutes of single frames: the byte budget is normally reached first. */
#define MAX_ENTRIES 65536

/* Emu thread only, between frames. */
static struct PlusRewindBuffer* g_buffer;
static void* g_frame;
static size_t g_size;

static void stop(void) {
    plus_rewind_destroy(g_buffer);
    g_buffer = NULL;
    free(g_frame);
    g_frame = NULL;
    g_size = 0;
}

JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_start(JNIEnv* env, jobject thiz, jlong capacityBytes) {
    stop();
    struct mCore* core = gbaduo_active_core();
    if (!core || capacityBytes <= 0) return JNI_FALSE;
    size_t size = core->stateSize(core);
    g_frame = malloc(size);
    g_buffer = g_frame ? plus_rewind_create(size, (size_t) capacityBytes, MAX_ENTRIES) : NULL;
    if (!g_buffer) {
        stop();
        return JNI_FALSE;
    }
    g_size = size;
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_stop(JNIEnv* env, jobject thiz) {
    stop();
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_clear(JNIEnv* env, jobject thiz) {
    plus_rewind_clear(g_buffer);
}

JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_push(JNIEnv* env, jobject thiz) {
    struct mCore* core = gbaduo_active_core();
    if (!core || !g_buffer || core->stateSize(core) != g_size) return JNI_FALSE;
    if (!core->saveState(core, g_frame)) return JNI_FALSE;
    return plus_rewind_push(g_buffer, g_frame) ? JNI_TRUE : JNI_FALSE;
}

/* 0 nothing to go back to, 1 the oldest point (loaded again), 2 one point back; 0 also when the core refused the state. */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_pop(JNIEnv* env, jobject thiz) {
    struct mCore* core = gbaduo_active_core();
    if (!core || !g_buffer || core->stateSize(core) != g_size) return PLUS_REWIND_EMPTY;
    int result = plus_rewind_pop(g_buffer, g_frame);
    if (result == PLUS_REWIND_EMPTY) return result;
    if (!core->loadState(core, g_frame)) {
        plus_rewind_clear(g_buffer);
        return PLUS_REWIND_EMPTY;
    }
    return result;
}

/* Records a point for the rewind screen: its number, or -1 when there is none. */
JNIEXPORT jlong JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_mark(JNIEnv* env, jobject thiz) {
    struct mCore* core = gbaduo_active_core();
    if (!core || !g_buffer || core->stateSize(core) != g_size) return -1;
    if (!core->saveState(core, g_frame)) return -1;
    return plus_rewind_push(g_buffer, g_frame) ? (jlong) plus_rewind_newest(g_buffer) : -1;
}

JNIEXPORT jlong JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_oldestPoint(JNIEnv* env, jobject thiz) {
    return (jlong) plus_rewind_oldest(g_buffer);
}

/* Goes back to a point [mark] gave the number of; the points after it are forgotten. */
JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_loadPoint(JNIEnv* env, jobject thiz, jlong point) {
    struct mCore* core = gbaduo_active_core();
    if (!core || !g_buffer || core->stateSize(core) != g_size) return JNI_FALSE;
    if (!plus_rewind_seek(g_buffer, point, g_frame)) return JNI_FALSE;
    return core->loadState(core, g_frame) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_bytes(JNIEnv* env, jobject thiz) {
    return (jlong) plus_rewind_bytes(g_buffer);
}
