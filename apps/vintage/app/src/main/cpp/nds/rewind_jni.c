#include <jni.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdlib.h>
#include <sys/resource.h>

#include "core_api.h"
#include "rewind_buffer.h"

/* About 18 minutes of single frames: the byte budget is normally reached first. */
#define MAX_ENTRIES 65536

/*
 * The emu thread takes each point (the core's state, between frames) and a worker thread adds it to the history: on
 * the DS a state is ~19 MB, and working out what changed since the last point took longer than a frame. While the
 * worker is still busy with the last point a new one is skipped. Loading a point (rewinding) waits for the worker.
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

static void* worker(void* unused) {
    (void) unused;
    setpriority(PRIO_PROCESS, 0, 0); /* below the emu thread it was started from: it must not take a frame's time */
    pthread_mutex_lock(&g_lock);
    for (;;) {
        while (!g_pending && !g_quit) pthread_cond_wait(&g_wake, &g_lock);
        if (g_quit) break;
        pthread_mutex_unlock(&g_lock);
        plus_rewind_push(g_buffer, g_taken);
        pthread_mutex_lock(&g_lock);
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
}

JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_start(JNIEnv* env, jobject thiz, jlong capacityBytes) {
    stop();
    if (!gbaduo_core_loaded() || capacityBytes <= 0) return JNI_FALSE;
    size_t size = gbaduo_state_size();
    g_taken = size ? malloc(size) : NULL;
    g_loaded = size ? malloc(size) : NULL;
    g_buffer = g_taken && g_loaded ? plus_rewind_create(size, (size_t) capacityBytes, MAX_ENTRIES) : NULL;
    if (!g_buffer || pthread_create(&g_worker, NULL, worker, NULL) != 0) {
        stop();
        return JNI_FALSE;
    }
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
}

JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_push(JNIEnv* env, jobject thiz) {
    if (!g_buffer || gbaduo_state_size() != g_size) return JNI_FALSE;
    pthread_mutex_lock(&g_lock);
    bool busy = g_pending;
    pthread_mutex_unlock(&g_lock);
    if (busy) return JNI_TRUE; /* the last point is still being added: skip this one */
    if (!gbaduo_state_save(g_taken, g_size)) return JNI_FALSE;
    pthread_mutex_lock(&g_lock);
    g_pending = true;
    pthread_cond_signal(&g_wake);
    pthread_mutex_unlock(&g_lock);
    return JNI_TRUE;
}

/* 0 nothing to go back to, 1 the oldest point (loaded again), 2 one point back; 0 also when the core refused the state. */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_pop(JNIEnv* env, jobject thiz) {
    if (!g_buffer || gbaduo_state_size() != g_size) return PLUS_REWIND_EMPTY;
    wait_idle();
    int result = plus_rewind_pop(g_buffer, g_loaded);
    if (result == PLUS_REWIND_EMPTY) return result;
    if (!gbaduo_state_load(g_loaded, g_size)) {
        plus_rewind_clear(g_buffer);
        return PLUS_REWIND_EMPTY;
    }
    return result;
}

JNIEXPORT jlong JNICALL
Java_com_khumam_gbaduo_emu_RewindNative_bytes(JNIEnv* env, jobject thiz) {
    wait_idle();
    return (jlong) plus_rewind_bytes(g_buffer);
}
