#include <jni.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/resource.h>

#include "core_api.h"
#include "ds_rewind.h"
#include "rewind_buffer.h"

/* About 18 minutes of single frames: the byte budget is normally reached first. */
#define MAX_ENTRIES 65536

/*
 * The DS rewind. A state is ~19 MB, far too much to keep one for every frame, so it keeps two things:
 *
 * - points: a state every few frames (the history in rewind_buffer.c). The emu thread takes each point (between frames)
 *   and a worker thread adds it to the history: working out what changed since the last point takes longer than a
 *   frame. While the worker is still busy with the last point a new one is skipped. Each point remembers its frame.
 * - every frame's picture (both screens at 256x192) and input, in a ring as long as the memory allows.
 *
 * Holding rewind walks back through the pictures one frame at a time without running the game, so it is smooth and
 * cheap. Letting go loads the newest point at or before the frame on screen and plays the recorded input forward to
 * that frame, so the game goes on from exactly what was shown.
 *
 * The JNI calls are on the emu thread only.
 */
static struct PlusRewindBuffer* g_buffer;
static void* g_taken;   /* the point the worker adds: the emu thread fills it only while the worker is idle */
static void* g_loaded;  /* where a point is rebuilt for loading: emu thread only */
static size_t g_size;

static pthread_t g_worker;
static bool g_workerRunning;
static pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t g_wake = PTHREAD_COND_INITIALIZER;
static pthread_cond_t g_idle = PTHREAD_COND_INITIALIZER;
static bool g_pending;  /* under g_lock: g_taken holds a point for the worker */
static bool g_quit;     /* under g_lock */
static int64_t g_pendingFrame; /* under g_lock: the frame g_taken was taken after */

/* Under g_lock: the frame of every point in the history, oldest first (as many as plus_rewind_points). */
static int64_t g_pointFrames[MAX_ENTRIES];
static size_t g_pointFirst, g_pointCount;

/* Emu thread only: the picture and input ring, and where the rewind is. */
#define PIC_WORDS (DSDUO_PIC_W * DSDUO_PIC_H * 2)
struct Input { uint32_t keys; int16_t x, y; uint8_t down; };
static uint16_t* g_pics;
static int64_t* g_picFrame;
static struct Input* g_inputs;
static int64_t g_picCap;
static int64_t g_frameNo;     /* frames played since the rewind started */
static int64_t g_shown = -1;  /* while rewinding: the frame whose picture is on screen */

static void points_trim(void) {
    size_t keep = plus_rewind_points(g_buffer);
    while (g_pointCount > keep) {
        g_pointFirst = (g_pointFirst + 1) % MAX_ENTRIES;
        g_pointCount--;
    }
}

static void* worker(void* unused) {
    (void) unused;
    setpriority(PRIO_PROCESS, 0, 0); /* below the emu thread it was started from: it must not take a frame's time */
    pthread_mutex_lock(&g_lock);
    for (;;) {
        while (!g_pending && !g_quit) pthread_cond_wait(&g_wake, &g_lock);
        if (g_quit) break;
        pthread_mutex_unlock(&g_lock);
        bool ok = plus_rewind_push(g_buffer, g_taken);
        pthread_mutex_lock(&g_lock);
        if (ok) {
            if (g_pointCount == MAX_ENTRIES) { g_pointFirst = (g_pointFirst + 1) % MAX_ENTRIES; g_pointCount--; }
            g_pointFrames[(g_pointFirst + g_pointCount) % MAX_ENTRIES] = g_pendingFrame;
            g_pointCount++;
        }
        points_trim();
        g_pending = false;
        pthread_cond_broadcast(&g_idle);
    }
    pthread_mutex_unlock(&g_lock);
    return NULL;
}

static void wait_idle(void) {
    pthread_mutex_lock(&g_lock);
    while (g_pending) pthread_cond_wait(&g_idle, &g_lock);
    pthread_mutex_unlock(&g_lock);
}

static void stop(void) {
    if (g_workerRunning) {
        pthread_mutex_lock(&g_lock);
        g_quit = true;
        pthread_cond_broadcast(&g_wake);
        pthread_mutex_unlock(&g_lock);
        pthread_join(g_worker, NULL);
        g_workerRunning = false;
    }
    g_quit = false;
    g_pending = false;
    plus_rewind_destroy(g_buffer);
    g_buffer = NULL;
    free(g_taken);
    g_taken = NULL;
    free(g_loaded);
    g_loaded = NULL;
    g_size = 0;
    free(g_pics);
    g_pics = NULL;
    free(g_picFrame);
    g_picFrame = NULL;
    free(g_inputs);
    g_inputs = NULL;
    g_picCap = 0;
    g_pointFirst = g_pointCount = 0;
    g_frameNo = 0;
    g_shown = -1;
}

/* Hands the state now to the worker as the point after frame [frame]; skipped while the worker is busy. */
static bool take_point(int64_t frame, const void* state) {
    pthread_mutex_lock(&g_lock);
    bool busy = g_pending;
    pthread_mutex_unlock(&g_lock);
    if (busy) return true; /* the last point is still being added: skip this one */
    if (state) memcpy(g_taken, state, g_size);
    else if (!gbaduo_state_save(g_taken, g_size)) return false;
    pthread_mutex_lock(&g_lock);
    g_pendingFrame = frame;
    g_pending = true;
    pthread_cond_signal(&g_wake);
    pthread_mutex_unlock(&g_lock);
    return true;
}

static bool pic_has(int64_t frame) {
    return frame >= 0 && g_picCap > 0 && g_picFrame[frame % g_picCap] == frame;
}

JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_start(JNIEnv* env, jobject thiz, jlong capacityBytes) {
    stop();
    if (!gbaduo_core_loaded() || capacityBytes <= 0) return JNI_FALSE;
    size_t size = gbaduo_state_size();
    g_taken = size ? malloc(size) : NULL;
    g_loaded = size ? malloc(size) : NULL;
    g_buffer = g_taken && g_loaded ? plus_rewind_create(size, (size_t) capacityBytes, MAX_ENTRIES) : NULL;
    /* The pictures get as much memory as the points: about a second for every 12 MB. */
    int64_t perFrame = (int64_t) (PIC_WORDS * sizeof(uint16_t) + sizeof(int64_t) + sizeof(struct Input));
    int64_t cap = (int64_t) capacityBytes / perFrame;
    if (cap < 60) cap = 60;
    g_pics = g_buffer ? malloc((size_t) cap * PIC_WORDS * sizeof(uint16_t)) : NULL;
    g_picFrame = g_pics ? malloc((size_t) cap * sizeof(int64_t)) : NULL;
    g_inputs = g_picFrame ? calloc((size_t) cap, sizeof(struct Input)) : NULL;
    if (!g_inputs || pthread_create(&g_worker, NULL, worker, NULL) != 0) {
        stop();
        return JNI_FALSE;
    }
    for (int64_t i = 0; i < cap; i++) g_picFrame[i] = -1;
    g_picCap = cap;
    g_workerRunning = true;
    g_size = size;
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_stop(JNIEnv* env, jobject thiz) {
    stop();
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_clear(JNIEnv* env, jobject thiz) {
    wait_idle();
    plus_rewind_clear(g_buffer);
    pthread_mutex_lock(&g_lock);
    g_pointFirst = g_pointCount = 0;
    pthread_mutex_unlock(&g_lock);
    g_shown = -1;
}

/* After every played frame: its picture and input. */
JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_record(JNIEnv* env, jobject thiz) {
    if (!g_buffer || !g_picCap) return;
    g_frameNo++;
    int64_t slot = g_frameNo % g_picCap;
    dsduo_picture_take(g_pics + slot * PIC_WORDS);
    int x, y;
    bool down;
    dsduo_last_input(&g_inputs[slot].keys, &x, &y, &down);
    g_inputs[slot].x = (int16_t) x;
    g_inputs[slot].y = (int16_t) y;
    g_inputs[slot].down = down ? 1 : 0;
    g_picFrame[slot] = g_frameNo;
}

JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_push(JNIEnv* env, jobject thiz) {
    if (!g_buffer) return JNI_FALSE;
    return take_point(g_frameNo, NULL) ? JNI_TRUE : JNI_FALSE;
}

/*
 * While rewind is held, each displayed frame: the picture [frames] frames back (the granularity the player chose), or as
 * far as there is. 2 stepped, 1 at the oldest (holds).
 */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_pictureBack(JNIEnv* env, jobject thiz, jint frames) {
    if (!g_buffer || !g_picCap) return PLUS_REWIND_EMPTY;
    if (g_shown < 0) g_shown = g_frameNo;
    pthread_mutex_lock(&g_lock);
    int64_t oldest = g_pointCount ? g_pointFrames[g_pointFirst] : -1;
    pthread_mutex_unlock(&g_lock);
    if (oldest < 0) { g_shown = -1; return PLUS_REWIND_EMPTY; }
    int64_t target = g_shown - (frames < 1 ? 1 : frames);
    if (target < oldest) target = oldest;
    while (target < g_shown && !pic_has(target)) target++;
    if (target >= g_shown) return PLUS_REWIND_OLDEST;
    dsduo_picture_show(g_pics + (target % g_picCap) * PIC_WORDS);
    g_shown = target;
    return PLUS_REWIND_STEPPED;
}

/*
 * Rewind let go: the game goes on from the frame on screen. With [apply] false (a state was just loaded instead) the
 * rewound frames are simply forgotten. True when the game was moved.
 */
JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_resumeAt(JNIEnv* env, jobject thiz, jboolean apply) {
    int64_t target = g_shown;
    g_shown = -1;
    if (!g_buffer || target < 0 || target >= g_frameNo || !apply) return JNI_FALSE;
    wait_idle(); /* the worker is idle from here on: the point list is the emu thread's */
    int64_t pointFrame = -1;
    while (g_pointCount) {
        int64_t newest = g_pointFrames[(g_pointFirst + g_pointCount - 1) % MAX_ENTRIES];
        int result = plus_rewind_pop(g_buffer, g_loaded);
        if (result == PLUS_REWIND_EMPTY) break;
        if (result == PLUS_REWIND_STEPPED) g_pointCount--;
        if (newest <= target || result == PLUS_REWIND_OLDEST) { pointFrame = newest; break; }
    }
    if (pointFrame < 0 || pointFrame > target || !gbaduo_state_load(g_loaded, g_size)) {
        plus_rewind_clear(g_buffer);
        g_pointFirst = g_pointCount = 0;
        return JNI_FALSE;
    }
    /* The point just loaded goes back in the history, so it can be rewound to again. */
    if (g_pointCount == 0 || g_pointFrames[(g_pointFirst + g_pointCount - 1) % MAX_ENTRIES] != pointFrame) take_point(pointFrame, g_loaded);
    /* Play the recorded input forward to the frame that was on screen. */
    int64_t frame = pointFrame;
    while (frame < target && pic_has(frame + 1)) {
        const struct Input* in = &g_inputs[(frame + 1) % g_picCap];
        dsduo_replay_frame(in->keys, in->x, in->y, in->down != 0);
        frame++;
    }
    dsduo_audio_discard();
    if (pic_has(frame)) dsduo_picture_show(g_pics + (frame % g_picCap) * PIC_WORDS);
    g_frameNo = frame;
    return JNI_TRUE;
}

/* 0 nothing to go back to, 1 the oldest point (loaded again), 2 one point back; 0 also when the core refused the state. */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_pop(JNIEnv* env, jobject thiz) {
    if (!g_buffer) return PLUS_REWIND_EMPTY;
    wait_idle();
    int result = plus_rewind_pop(g_buffer, g_loaded);
    if (result == PLUS_REWIND_EMPTY) return result;
    if (result == PLUS_REWIND_STEPPED && g_pointCount) g_pointCount--;
    if (!gbaduo_state_load(g_loaded, g_size)) {
        plus_rewind_clear(g_buffer);
        g_pointFirst = g_pointCount = 0;
        return PLUS_REWIND_EMPTY;
    }
    return result;
}

/* Records a point for the rewind screen: its number, or -1 when there is none (the worker is busy, or the core refused). */
JNIEXPORT jlong JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_mark(JNIEnv* env, jobject thiz) {
    if (!g_buffer || gbaduo_state_size() != g_size) return -1;
    pthread_mutex_lock(&g_lock);
    bool busy = g_pending;
    pthread_mutex_unlock(&g_lock);
    if (busy) return -1;
    int64_t number = plus_rewind_newest(g_buffer) + 1; /* the worker is idle: the next point is this one */
    return take_point(g_frameNo, NULL) ? (jlong) number : -1;
}

JNIEXPORT jlong JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_oldestPoint(JNIEnv* env, jobject thiz) {
    wait_idle();
    return (jlong) plus_rewind_oldest(g_buffer);
}

/* Goes back to a point [mark] gave the number of; the points after it are forgotten. */
JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_loadPoint(JNIEnv* env, jobject thiz, jlong point) {
    if (!g_buffer || gbaduo_state_size() != g_size) return JNI_FALSE;
    wait_idle();
    if (!plus_rewind_seek(g_buffer, point, g_loaded)) return JNI_FALSE;
    g_pointCount = plus_rewind_points(g_buffer);
    if (!gbaduo_state_load(g_loaded, g_size)) return JNI_FALSE;
    dsduo_audio_discard();
    return JNI_TRUE;
}

JNIEXPORT jlong JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_bytes(JNIEnv* env, jobject thiz) {
    wait_idle();
    return (jlong) plus_rewind_bytes(g_buffer);
}
