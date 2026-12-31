// The emulator core behind NativeCore: a small libretro frontend around PPSSPP (engine/ppsspp), which is built as its
// own shared library (libppsspp_libretro.so, by the :pspcore module) and opened with dlopen, the way RetroArch loads
// cores.
//
// One game at a time, process-global. Every NativeCore call that touches the core runs on the emu thread,
// between frames, except setOption and setAnalog, which any thread may call.
//
// PPSSPP runs the PSP on a thread of its own and hands each frame's drawing over; retro_run, on this thread, does the
// OpenGL ES 3 calls. This thread has its own EGL context (a small off-screen surface) and the frame is drawn into a
// framebuffer object of ours, which is read back into videoBuffer as RGBA8888 (the app's game view draws it in its own
// context, like every other console's picture). The picture is laid out as the PSP's 480x272 (FRAME_W x FRAME_H); the
// frame itself is drawn at the resolution chosen in PSP settings.
//
// The game (.iso, .cso, .chd or .pbp) is read by the core as it plays, through the descriptor the app holds (fdfile.h).
// What the libretro API lacks comes from pspcore/shim (retro_gbaduo_*).

#include <jni.h>
#include <dirent.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>
#include <sys/stat.h>
#include <sys/syscall.h>
#include <android/log.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>

#include "libretro.h"

#include "bus.h"
#include "core_api.h"
#include "fdfile.h"
#include "script.h"
#include "wide.h"

#define LOG_TAG "PspDuoCore"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#define CORE_LIBRARY "libppsspp_libretro.so"

#define FRAME_W GBADUO_FRAME_W
#define FRAME_H GBADUO_FRAME_H
/* The largest picture read back: 4x the PSP's, the most PSP settings offer. */
#define VIDEO_MAX_W (FRAME_W * 4)
#define VIDEO_MAX_H (FRAME_H * 4)

/* Where the PSP has its memory: 8 MB of the system's, then the game's. */
#define RAM_BASE 0x08000000u

/* A game that hasn't started after this long isn't going to. */
#define BOOT_TIMEOUT_MS 60000

#define AUDIO_IN_CAP 16384 /* stereo frames waiting to be resampled */

#define MAX_OPTIONS 192

struct LibretroApi {
    void* handle;
    void (*init)(void);
    void (*deinit)(void);
    unsigned (*api_version)(void);
    void (*get_system_av_info)(struct retro_system_av_info*);
    void (*set_environment)(retro_environment_t);
    void (*set_video_refresh)(retro_video_refresh_t);
    void (*set_audio_sample)(retro_audio_sample_t);
    void (*set_audio_sample_batch)(retro_audio_sample_batch_t);
    void (*set_input_poll)(retro_input_poll_t);
    void (*set_input_state)(retro_input_state_t);
    void (*set_controller_port_device)(unsigned, unsigned);
    void (*reset)(void);
    void (*run)(void);
    size_t (*serialize_size)(void);
    bool (*serialize)(void*, size_t);
    bool (*unserialize)(const void*, size_t);
    bool (*load_game)(const struct retro_game_info*);
    void (*unload_game)(void);
    void* (*get_memory_data)(unsigned);
    size_t (*get_memory_size)(unsigned);
    /* ours: see pspcore/shim/gbaduo_shim.cpp */
    int (*boot_state)(void);
    void (*disc_id)(char*, size_t);
    void (*set_cheats)(const char*);
    void* (*disc_open)(const char*);
    int (*disc_read)(void*, uint32_t, void*);
    void (*disc_close)(void*);
    size_t (*pack_bound)(size_t);
    size_t (*pack)(void*, size_t, const void*, size_t);
    size_t (*unpack)(void*, size_t, const void*, size_t);
};

struct Gl {
    EGLDisplay display;
    EGLContext context;
    EGLSurface surface;
    GLuint fbo, color, depth;
    int fboW, fboH;
};

struct CoreState {
    bool loaded;
    struct LibretroApi api;
    struct retro_hw_render_callback hw;
    bool hasHw;
    bool shutdown;                /* the core gave up (a game that can't boot) */
    struct Gl gl;
    uint32_t* video;              /* videoW x videoH, rows packed, RGBA8888; room for VIDEO_MAX_W x VIDEO_MAX_H */
    unsigned videoW, videoH;      /* the last frame's size */
    uint32_t crc32;
    char gameCode[GBADUO_GAME_CODE_SIZE]; /* "ULUS-10041", or empty */
    char gamePath[1024];
    char systemDir[1024];
    char memstickDir[1024];
    uint64_t frameCounter;
    uint32_t keys;
    double sampleRate;
    double fps;
    double outRate;
    bool presented;               /* the last runFrame put a new picture in [video] */
    bool skipReadback;            /* the next frame isn't shown: don't read its picture back */
    bool readThisRun;             /* the last retro_run started a picture's copy back */
    uint32_t pictureSerial;       /* counts the pictures put into g.video */
    uint64_t videoFrame;          /* the game frame (g.frameCounter) the picture in g.video was drawn in */
};

static struct CoreState g;

/* The stick, -32767..32767 per axis (y down); any thread writes it, the core reads it in retro_run. */
static _Atomic int32_t g_analog[2];

static int16_t g_audioIn[AUDIO_IN_CAP * 2];
static int g_audioInFrames;
static double g_audioPos;

/* ---- core options (see psx/core.c: the same scheme) ------------------------------------------- */

struct Option {
    char key[64];
    char value[64];
    bool overridden;
};

static pthread_mutex_t g_optionsLock = PTHREAD_MUTEX_INITIALIZER;
static struct Option g_options[MAX_OPTIONS];
static int g_optionCount;
static bool g_optionsChanged;

static struct Option* find_option(const char* key) {
    for (int i = 0; i < g_optionCount; i++) {
        if (strcmp(g_options[i].key, key) == 0) return &g_options[i];
    }
    return NULL;
}

static struct Option* add_option(const char* key) {
    struct Option* option = find_option(key);
    if (option || g_optionCount >= MAX_OPTIONS || strlen(key) >= sizeof(option->key)) return option;
    option = &g_options[g_optionCount++];
    memset(option, 0, sizeof(*option));
    snprintf(option->key, sizeof(option->key), "%s", key);
    return option;
}

static void define_options(const struct retro_variable* vars) {
    pthread_mutex_lock(&g_optionsLock);
    for (; vars && vars->key; vars++) {
        struct Option* option = add_option(vars->key);
        if (!option || option->overridden || !vars->value) continue;
        const char* values = strstr(vars->value, "; ");
        values = values ? values + 2 : vars->value;
        size_t n = strcspn(values, "|");
        if (n >= sizeof(option->value)) n = sizeof(option->value) - 1;
        memcpy(option->value, values, n);
        option->value[n] = '\0';
    }
    pthread_mutex_unlock(&g_optionsLock);
}

static bool get_option(struct retro_variable* var) {
    if (!var || !var->key) return false;
    pthread_mutex_lock(&g_optionsLock);
    struct Option* option = find_option(var->key);
    var->value = option && option->value[0] ? option->value : NULL;
    pthread_mutex_unlock(&g_optionsLock);
    return var->value != NULL;
}

/* What this app always wants, whatever the core's defaults. Set before the core lists its options, so they count as
 * the app's. */
static void set_fixed_option(const char* key, const char* value) {
    pthread_mutex_lock(&g_optionsLock);
    struct Option* option = add_option(key);
    if (option) {
        snprintf(option->value, sizeof(option->value), "%s", value);
        option->overridden = true;
    }
    pthread_mutex_unlock(&g_optionsLock);
}

static void set_fixed_options(void) {
    set_fixed_option("ppsspp_backend", "opengl");
    set_fixed_option("ppsspp_cpu_core", "JIT");
    /* Every retro_run is one frame of the PSP's screen, 59.94 a second, whatever the game draws at. */
    set_fixed_option("ppsspp_frame_duplication", "enabled");
    set_fixed_option("ppsspp_detect_vsync_swap_interval", "disabled");
    set_fixed_option("ppsspp_cheats", "enabled");
    set_fixed_option("ppsspp_software_rendering", "disabled");
    set_fixed_option("ppsspp_vr_mode", "disabled");
    /* All 272 lines, not the 270 of an exact 16:9. */
    set_fixed_option("ppsspp_cropto16x9", "disabled");
#ifdef _WIN32
    /* This core can't catch a game's bad memory reads on Windows, so it checks each one instead. */
    set_fixed_option("ppsspp_fast_memory", "disabled");
#endif
    /* No network play. */
    set_fixed_option("ppsspp_enable_wlan", "disabled");
    set_fixed_option("ppsspp_enable_upnp", "disabled");
    /* The app's own stick code has the dead zone. */
    set_fixed_option("ppsspp_analog_deadzone", "0.0");
}

/* ---- EGL and the frame's framebuffer ----------------------------------------------------------- */

static bool egl_up(void) {
    g.gl.display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (g.gl.display == EGL_NO_DISPLAY || !eglInitialize(g.gl.display, NULL, NULL)) {
        LOGE("no EGL display");
        g.gl.display = EGL_NO_DISPLAY;
        return false;
    }
    const EGLint configAttribs[] = {
        EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
#ifdef VDP_DESKTOP_GL
        EGL_RENDERABLE_TYPE, EGL_OPENGL_BIT,
#else
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR,
#endif
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
        EGL_DEPTH_SIZE, 24, EGL_STENCIL_SIZE, 8,
        EGL_NONE,
    };
    EGLConfig config;
    EGLint count = 0;
    if (!eglChooseConfig(g.gl.display, configAttribs, &config, 1, &count) || count < 1) {
        LOGE("no EGL config for OpenGL ES 3");
        return false;
    }
#ifdef VDP_DESKTOP_GL
    /* A PC's core is built for the desktop's own OpenGL. */
    eglBindAPI(EGL_OPENGL_API);
    const EGLint contextAttribs[] = {EGL_CONTEXT_MAJOR_VERSION, 3, EGL_CONTEXT_MINOR_VERSION, 3,
        EGL_CONTEXT_OPENGL_PROFILE_MASK, EGL_CONTEXT_OPENGL_COMPATIBILITY_PROFILE_BIT, EGL_NONE};
    g.gl.context = eglCreateContext(g.gl.display, config, EGL_NO_CONTEXT, contextAttribs);
#else
    eglBindAPI(EGL_OPENGL_ES_API);
    const EGLint contextAttribs[] = {EGL_CONTEXT_MAJOR_VERSION, 3, EGL_CONTEXT_MINOR_VERSION, 2, EGL_NONE};
    g.gl.context = eglCreateContext(g.gl.display, config, EGL_NO_CONTEXT, contextAttribs);
    if (g.gl.context == EGL_NO_CONTEXT) {
        const EGLint es30[] = {EGL_CONTEXT_MAJOR_VERSION, 3, EGL_CONTEXT_MINOR_VERSION, 0, EGL_NONE};
        g.gl.context = eglCreateContext(g.gl.display, config, EGL_NO_CONTEXT, es30);
    }
#endif
    if (g.gl.context == EGL_NO_CONTEXT) {
        LOGE("no OpenGL ES 3 context (0x%x)", eglGetError());
        return false;
    }
    const EGLint surfaceAttribs[] = {EGL_WIDTH, 16, EGL_HEIGHT, 16, EGL_NONE};
    g.gl.surface = eglCreatePbufferSurface(g.gl.display, config, surfaceAttribs);
    if (g.gl.surface == EGL_NO_SURFACE || !eglMakeCurrent(g.gl.display, g.gl.surface, g.gl.surface, g.gl.context)) {
        LOGE("cannot make the EGL context current (0x%x)", eglGetError());
        return false;
    }
    LOGI("OpenGL ES: %s / %s", (const char*) glGetString(GL_VERSION), (const char*) glGetString(GL_RENDERER));
    return true;
}

static void fbo_free(void) {
    if (g.gl.fbo) glDeleteFramebuffers(1, &g.gl.fbo);
    if (g.gl.color) glDeleteTextures(1, &g.gl.color);
    if (g.gl.depth) glDeleteRenderbuffers(1, &g.gl.depth);
    g.gl.fbo = g.gl.color = g.gl.depth = 0;
    g.gl.fboW = g.gl.fboH = 0;
}

/* The framebuffer the core draws its frames into ([width] x [height], with depth and stencil, as it asks). Its name
 * stays the same when the resolution changes: the core keeps it. */
static bool fbo_up(int width, int height) {
    if (width < 1) width = FRAME_W;
    if (height < 1) height = FRAME_H;
    if (width > VIDEO_MAX_W) width = VIDEO_MAX_W;
    if (height > VIDEO_MAX_H) height = VIDEO_MAX_H;
    if (g.gl.fbo && g.gl.fboW == width && g.gl.fboH == height) return true;
    if (g.gl.color) glDeleteTextures(1, &g.gl.color);
    if (g.gl.depth) glDeleteRenderbuffers(1, &g.gl.depth);
    glGenTextures(1, &g.gl.color);
    glBindTexture(GL_TEXTURE_2D, g.gl.color);
    glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA8, width, height);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
    glGenRenderbuffers(1, &g.gl.depth);
    glBindRenderbuffer(GL_RENDERBUFFER, g.gl.depth);
    glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, width, height);
    if (!g.gl.fbo) glGenFramebuffers(1, &g.gl.fbo);
    glBindFramebuffer(GL_FRAMEBUFFER, g.gl.fbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, g.gl.color, 0);
    glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, GL_RENDERBUFFER, g.gl.depth);
    GLenum status = glCheckFramebufferStatus(GL_FRAMEBUFFER);
    glClearColor(0, 0, 0, 1);
    glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT | GL_STENCIL_BUFFER_BIT);
    glBindTexture(GL_TEXTURE_2D, 0);
    glBindRenderbuffer(GL_RENDERBUFFER, 0);
    if (status != GL_FRAMEBUFFER_COMPLETE) {
        LOGE("frame buffer incomplete (0x%x) at %dx%d", status, width, height);
        fbo_free();
        return false;
    }
    g.gl.fboW = width;
    g.gl.fboH = height;
    LOGI("frame buffer %dx%d", width, height);
    return true;
}

static void read_free(void);

static void egl_down(void) {
    if (g.gl.display == EGL_NO_DISPLAY) return;
    if (g.gl.context != EGL_NO_CONTEXT) {
        read_free();
        fbo_free();
    }
    eglMakeCurrent(g.gl.display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    if (g.gl.surface != EGL_NO_SURFACE) eglDestroySurface(g.gl.display, g.gl.surface);
    if (g.gl.context != EGL_NO_CONTEXT) eglDestroyContext(g.gl.display, g.gl.context);
    eglTerminate(g.gl.display);
    g.gl.display = EGL_NO_DISPLAY;
    g.gl.context = EGL_NO_CONTEXT;
    g.gl.surface = EGL_NO_SURFACE;
}

static uintptr_t hw_framebuffer(void) {
    return g.gl.fbo;
}

static retro_proc_address_t hw_proc_address(const char* name) {
    void* proc = (void*) eglGetProcAddress(name);
    if (!proc) {
        static void* gles;
        if (!gles) gles = dlopen("libGLESv3.so", RTLD_NOW | RTLD_LOCAL);
        if (gles) proc = dlsym(gles, name);
    }
    return (retro_proc_address_t) proc;
}

/*
 * The pictures come back from the GPU without the emu thread waiting on it (see n64/core.c, the same scheme): each new
 * frame is copied into one of three pixel buffers on the GPU's own time, and the newest copy that is done is taken into
 * [g.video], a game frame or two later. It waits only when all three copies are still on their way.
 */
#define READ_SLOTS 3
static struct {
    GLuint pbo[READ_SLOTS];
    size_t size[READ_SLOTS];
    GLsync fence[READ_SLOTS];
    unsigned w[READ_SLOTS], h[READ_SLOTS];
    uint64_t frame[READ_SLOTS];   /* the game frame (g.frameCounter) each picture was drawn in */
    int next;
    int pending[READ_SLOTS];      /* the slots whose pictures are on their way, oldest first */
    int pendingCount;
} g_read;

static void read_free(void) {
    for (int i = 0; i < READ_SLOTS; i++) {
        if (g_read.fence[i]) glDeleteSync(g_read.fence[i]);
        g_read.fence[i] = 0;
    }
    glDeleteBuffers(READ_SLOTS, g_read.pbo);
    memset(&g_read, 0, sizeof(g_read));
}

/* One row of the picture into [out], opaque; whether it differs from the row that was there. */
static bool take_row(uint32_t* restrict out, const uint32_t* restrict in, unsigned width) {
    uint32_t changed = 0;
    for (unsigned x = 0; x < width; x++) {
        uint32_t pixel = in[x] | 0xFF000000u;
        changed |= out[x] ^ pixel;
        out[x] = pixel;
    }
    return changed != 0;
}

/*
 * The next picture whose copy is done, into [g.video]; with [wait], the oldest one on its way is waited for first.
 * Most games draw 20 or 30 pictures a second and the core repeats each on the frames between, so a picture counts as
 * new only when it differs from the one before. The framebuffer has its first row at the bottom, so rows are flipped.
 */
static void take_pending_wait(bool wait) {
    // Oldest first, one at a time, so no picture is skipped. Only when two or more are still queued behind it (the GPU
    // fell behind) is a done one passed over, so the picture doesn't stay late.
    int i = -1;
    while (g_read.pendingCount > 0 && (i < 0 || g_read.pendingCount >= 2)) {
        int k = g_read.pending[0];
        bool done = true;
        if (g_read.fence[k]) {
            GLenum r = glClientWaitSync(g_read.fence[k], wait ? GL_SYNC_FLUSH_COMMANDS_BIT : 0, wait ? 100000000ull : 0);
            done = r != GL_TIMEOUT_EXPIRED || wait;
            if (done) {
                glDeleteSync(g_read.fence[k]);
                g_read.fence[k] = 0;
            }
        }
        if (!done) break;
        memmove(g_read.pending, g_read.pending + 1, (size_t) (g_read.pendingCount - 1) * sizeof(int));
        g_read.pendingCount--;
        i = k;
        wait = false;
    }
    if (i < 0 || !g.video) return;
    unsigned width = g_read.w[i], height = g_read.h[i];
    glBindBuffer(GL_PIXEL_PACK_BUFFER, g_read.pbo[i]);
    const uint32_t* in = glMapBufferRange(GL_PIXEL_PACK_BUFFER, 0, (GLsizeiptr) width * height * 4, GL_MAP_READ_BIT);
    if (in) {
        bool changed = g.videoW != width || g.videoH != height;
        for (unsigned y = 0; y < height; y++) {
            changed |= take_row(g.video + (size_t) y * width, in + (size_t) (height - 1 - y) * width, width);
        }
        glUnmapBuffer(GL_PIXEL_PACK_BUFFER);
        g.videoW = width;
        g.videoH = height;
        if (changed) {
            g.presented = true;
            g.pictureSerial++;
            g.videoFrame = g_read.frame[i];
        }
    }
    glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
}

static void take_pending(void) { take_pending_wait(false); }

/* The frame the core just drew: starts its copy back from the GPU, and takes the newest one that is back. */
static void read_frame(unsigned width, unsigned height) {
    if (!g.gl.fbo || !g.video) return;
    if (width > (unsigned) g.gl.fboW) width = (unsigned) g.gl.fboW;
    if (height > (unsigned) g.gl.fboH) height = (unsigned) g.gl.fboH;
    if (width == 0 || height == 0) return;
    // Every buffer still on its way (a GPU far behind): wait for the oldest, the only time the emu thread waits.
    take_pending_wait(g_read.pendingCount >= READ_SLOTS);
    int i = g_read.next;
    g_read.next = (i + 1) % READ_SLOTS;
    size_t need = (size_t) width * height * 4;
    if (!g_read.pbo[i]) glGenBuffers(1, &g_read.pbo[i]);
    glBindBuffer(GL_PIXEL_PACK_BUFFER, g_read.pbo[i]);
    if (g_read.size[i] < need) {
        glBufferData(GL_PIXEL_PACK_BUFFER, (GLsizeiptr) need, NULL, GL_STREAM_READ);
        g_read.size[i] = need;
    }
    GLint previous = 0;
    glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING, &previous);
    glBindFramebuffer(GL_READ_FRAMEBUFFER, g.gl.fbo);
    glPixelStorei(GL_PACK_ALIGNMENT, 4);
    glReadPixels(0, 0, (GLsizei) width, (GLsizei) height, GL_RGBA, GL_UNSIGNED_BYTE, 0);
    glBindFramebuffer(GL_READ_FRAMEBUFFER, (GLuint) previous);
    glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
    if (g_read.fence[i]) glDeleteSync(g_read.fence[i]);
    g_read.fence[i] = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
    glFlush();
    g_read.w[i] = width;
    g_read.h[i] = height;
    g_read.frame[i] = g.frameCounter;
    g_read.pending[g_read.pendingCount++] = i;
}

/* ---- libretro callbacks -------------------------------------------------------------------- */

static void core_log(enum retro_log_level level, const char* fmt, ...) {
    char line[512];
    va_list args;
    va_start(args, fmt);
    vsnprintf(line, sizeof(line), fmt, args);
    va_end(args);
    int priority = level >= RETRO_LOG_ERROR ? ANDROID_LOG_ERROR
        : level == RETRO_LOG_WARN ? ANDROID_LOG_WARN
        : level == RETRO_LOG_INFO ? ANDROID_LOG_INFO : ANDROID_LOG_DEBUG;
    __android_log_print(priority, "ppsspp", "%s", line);
}

static void apply_av_info(const struct retro_system_av_info* info) {
    if (info->timing.sample_rate > 1000.0) g.sampleRate = info->timing.sample_rate;
    if (info->timing.fps > 1.0) g.fps = info->timing.fps;
}

static bool environment(unsigned cmd, void* data) {
    switch (cmd) {
    case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT:
        return *(const enum retro_pixel_format*) data == RETRO_PIXEL_FORMAT_XRGB8888;
    case RETRO_ENVIRONMENT_SET_HW_RENDER: {
        struct retro_hw_render_callback* hw = data;
        if (!hw) return false;
#ifdef VDP_DESKTOP_GL
        if (hw->context_type != RETRO_HW_CONTEXT_OPENGL && hw->context_type != RETRO_HW_CONTEXT_OPENGL_CORE) {
#else
        if (hw->context_type != RETRO_HW_CONTEXT_OPENGLES3 && hw->context_type != RETRO_HW_CONTEXT_OPENGLES2 &&
            hw->context_type != RETRO_HW_CONTEXT_OPENGLES_VERSION) {
#endif
            LOGE("the core asked for a renderer this app doesn't offer (%d)", hw->context_type);
            return false;
        }
        hw->get_current_framebuffer = hw_framebuffer;
        hw->get_proc_address = hw_proc_address;
        g.hw = *hw;
        g.hasHw = true;
        return true;
    }
    case RETRO_ENVIRONMENT_GET_PREFERRED_HW_RENDER:
#ifdef VDP_DESKTOP_GL
        *(unsigned*) data = RETRO_HW_CONTEXT_OPENGL;
#else
        *(unsigned*) data = RETRO_HW_CONTEXT_OPENGLES3;
#endif
        return true;
    case RETRO_ENVIRONMENT_GET_LOG_INTERFACE:
        ((struct retro_log_callback*) data)->log = core_log;
        return true;
    case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
        *(const char**) data = g.systemDir[0] ? g.systemDir : NULL;
        return g.systemDir[0] != '\0';
    case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
        *(const char**) data = g.memstickDir[0] ? g.memstickDir : NULL;
        return g.memstickDir[0] != '\0';
    case RETRO_ENVIRONMENT_GET_VFS_INTERFACE: {
        /* The game is an open document descriptor: the core reads it, and everything else, through fdfile.c. */
        struct retro_vfs_interface_info* info = data;
        if (!info || info->required_interface_version > 3) return false;
        info->required_interface_version = 3;
        info->iface = (struct retro_vfs_interface*) gbaduo_vfs_interface();
        return true;
    }
    case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS:
        return true;
    case RETRO_ENVIRONMENT_GET_CAN_DUPE:
        *(bool*) data = true;
        return true;
    case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO: {
        /* The resolution was changed in the menu (inside retro_run, on this thread). */
        const struct retro_system_av_info* info = data;
        apply_av_info(info);
        return !g.gl.fbo || fbo_up((int) info->geometry.max_width, (int) info->geometry.max_height);
    }
    case RETRO_ENVIRONMENT_SHUTDOWN:
        g.shutdown = true;
        return true;
    case RETRO_ENVIRONMENT_SET_VARIABLES:
        define_options((const struct retro_variable*) data);
        return true;
    case RETRO_ENVIRONMENT_GET_VARIABLE:
        return get_option((struct retro_variable*) data);
    case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
        pthread_mutex_lock(&g_optionsLock);
        *(bool*) data = g_optionsChanged;
        g_optionsChanged = false;
        pthread_mutex_unlock(&g_optionsLock);
        return true;
    case RETRO_ENVIRONMENT_GET_JIT_CAPABLE:
        *(bool*) data = true;
        return true;
    case RETRO_ENVIRONMENT_SET_GEOMETRY:
    case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
    case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO:
    case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_DISPLAY:
    case RETRO_ENVIRONMENT_SET_PERFORMANCE_LEVEL:
    case RETRO_ENVIRONMENT_SET_SUPPORT_ACHIEVEMENTS:
    case RETRO_ENVIRONMENT_SET_MEMORY_MAPS:
    case RETRO_ENVIRONMENT_SET_SERIALIZATION_QUIRKS:
    case RETRO_ENVIRONMENT_SET_MINIMUM_AUDIO_LATENCY:
        return true;
    default:
        /* Core options v1/v2 included: without them the core lists its options with SET_VARIABLES. */
        return false;
    }
}

static void video_refresh(const void* data, unsigned width, unsigned height, size_t pitch) {
    (void) pitch;
    if (data != RETRO_HW_FRAME_BUFFER_VALID || width == 0 || height == 0) return; /* nothing drawn: keep the last one */
    if (g.skipReadback) {
        g.presented = true; /* not shown (fast-forward), but a picture all the same */
        return;
    }
    g.readThisRun = true;
    read_frame(width, height);
}

static size_t audio_batch(const int16_t* data, size_t frames) {
    if (frames > AUDIO_IN_CAP) {
        data += (frames - AUDIO_IN_CAP) * 2;
        frames = AUDIO_IN_CAP;
    }
    if (g_audioInFrames + (int) frames > AUDIO_IN_CAP) {
        int drop = g_audioInFrames + (int) frames - AUDIO_IN_CAP;
        memmove(g_audioIn, g_audioIn + drop * 2, (size_t) (g_audioInFrames - drop) * 2 * sizeof(int16_t));
        g_audioInFrames -= drop;
        g_audioPos = 0.0;
    }
    memcpy(g_audioIn + g_audioInFrames * 2, data, frames * 2 * sizeof(int16_t));
    g_audioInFrames += (int) frames;
    return frames;
}

static void audio_sample(int16_t left, int16_t right) {
    int16_t frame[2] = {left, right};
    audio_batch(frame, 1);
}

static void input_poll(void) {}

/* GbaKeys bit for each RETRO_DEVICE_ID_JOYPAD_* id: A is Circle, B Cross, X Triangle, Y Square, as on the PS1. */
#define JOYPAD_IDS 12
static const uint32_t JOYPAD_BITS[JOYPAD_IDS] = {
    GBADUO_KEY_B, GBADUO_KEY_Y, GBADUO_KEY_SELECT, GBADUO_KEY_START,
    GBADUO_KEY_UP, GBADUO_KEY_DOWN, GBADUO_KEY_LEFT, GBADUO_KEY_RIGHT,
    GBADUO_KEY_A, GBADUO_KEY_X, GBADUO_KEY_L, GBADUO_KEY_R,
};

static int16_t input_state(unsigned port, unsigned device, unsigned index, unsigned id) {
    if (port != 0) return 0;
    unsigned type = device & RETRO_DEVICE_MASK;
    if (type == RETRO_DEVICE_ANALOG) {
        if (index != RETRO_DEVICE_INDEX_ANALOG_LEFT || id > RETRO_DEVICE_ID_ANALOG_Y) return 0;
        return (int16_t) atomic_load(&g_analog[id]);
    }
    if (type != RETRO_DEVICE_JOYPAD) return 0;
    if (id == RETRO_DEVICE_ID_JOYPAD_MASK) {
        int16_t mask = 0;
        for (unsigned i = 0; i < JOYPAD_IDS; i++) {
            if (g.keys & JOYPAD_BITS[i]) mask |= (int16_t) (1 << i);
        }
        return mask;
    }
    return id < JOYPAD_IDS && (g.keys & JOYPAD_BITS[id]) ? 1 : 0;
}

/* ---- the core library ---------------------------------------------------------------------- */

static bool open_core(struct LibretroApi* api) {
    memset(api, 0, sizeof(*api));
    api->handle = dlopen(CORE_LIBRARY, RTLD_NOW | RTLD_LOCAL);
    if (!api->handle) {
        LOGE("dlopen %s: %s", CORE_LIBRARY, dlerror());
        return false;
    }
#define SYM(field, name) \
    do { \
        *(void**) (&api->field) = dlsym(api->handle, name); \
        if (!api->field) { LOGE("missing %s", name); dlclose(api->handle); api->handle = NULL; return false; } \
    } while (0)
    SYM(init, "retro_init");
    SYM(deinit, "retro_deinit");
    SYM(api_version, "retro_api_version");
    SYM(get_system_av_info, "retro_get_system_av_info");
    SYM(set_environment, "retro_set_environment");
    SYM(set_video_refresh, "retro_set_video_refresh");
    SYM(set_audio_sample, "retro_set_audio_sample");
    SYM(set_audio_sample_batch, "retro_set_audio_sample_batch");
    SYM(set_input_poll, "retro_set_input_poll");
    SYM(set_input_state, "retro_set_input_state");
    SYM(set_controller_port_device, "retro_set_controller_port_device");
    SYM(reset, "retro_reset");
    SYM(run, "retro_run");
    SYM(serialize_size, "retro_serialize_size");
    SYM(serialize, "retro_serialize");
    SYM(unserialize, "retro_unserialize");
    SYM(load_game, "retro_load_game");
    SYM(unload_game, "retro_unload_game");
    SYM(get_memory_data, "retro_get_memory_data");
    SYM(get_memory_size, "retro_get_memory_size");
    SYM(boot_state, "retro_gbaduo_boot_state");
    SYM(disc_id, "retro_gbaduo_disc_id");
    SYM(set_cheats, "retro_gbaduo_set_cheats");
    SYM(disc_open, "retro_gbaduo_disc_open");
    SYM(disc_read, "retro_gbaduo_disc_read");
    SYM(disc_close, "retro_gbaduo_disc_close");
    SYM(pack_bound, "retro_gbaduo_pack_bound");
    SYM(pack, "retro_gbaduo_pack");
    SYM(unpack, "retro_gbaduo_unpack");
#undef SYM
    if (api->api_version() != RETRO_API_VERSION) {
        LOGE("libretro API %u, expected %u", api->api_version(), RETRO_API_VERSION);
        dlclose(api->handle);
        api->handle = NULL;
        return false;
    }
    return true;
}

/* The PSP's memory from 0x08000000: the system's 8 MB, then the game's. */
static uint8_t* ram(size_t* size) {
    if (!g.loaded) return NULL;
    uint8_t* memory = g.api.get_memory_data(RETRO_MEMORY_SYSTEM_RAM);
    if (size) *size = memory ? g.api.get_memory_size(RETRO_MEMORY_SYSTEM_RAM) : 0;
    return memory;
}

/* "ULUS10041" -> "ULUS-10041", as the library and pack manifests write it; anything else as it is. */
static void read_game_code(void) {
    char id[GBADUO_GAME_CODE_SIZE - 1] = "";
    g.api.disc_id(id, sizeof(id));
    if (strlen(id) == 9 && !strchr(id, '-')) snprintf(g.gameCode, sizeof(g.gameCode), "%.4s-%s", id, id + 4);
    else snprintf(g.gameCode, sizeof(g.gameCode), "%s", id);
}

/* The cheats of the game played last are still in the core's cheat files: only the app's own list turns any on. */
static void clear_cheat_files(void) {
    char folder[1100];
    snprintf(folder, sizeof(folder), "%s/PSP/Cheats", g.memstickDir);
    DIR* dir = opendir(folder);
    if (!dir) return;
    for (struct dirent* entry; (entry = readdir(dir));) {
        const char* dot = strrchr(entry->d_name, '.');
        if (!dot || strcmp(dot, ".ini") != 0) continue;
        char file[1400];
        snprintf(file, sizeof(file), "%s/%s", folder, entry->d_name);
        remove(file);
    }
    closedir(dir);
}

/* ---- core_api.h: what rewind, cheats and achievements use ---------------------------------- */

bool gbaduo_core_loaded(void) {
    return g.loaded;
}

/* A disc isn't held in memory. */
const void* gbaduo_rom(size_t* size) {
    if (size) *size = 0;
    return NULL;
}

const char* gbaduo_game_path(void) {
    return g.loaded ? g.gamePath : NULL;
}

void* gbaduo_ram(size_t* size) {
    if (size) *size = 0;
    return ram(size);
}

size_t gbaduo_state_size(void) {
    return g.loaded ? g.api.serialize_size() : 0;
}

bool gbaduo_state_save(void* buffer, size_t size) {
    return g.loaded && g.api.serialize(buffer, size);
}

bool gbaduo_state_load(const void* buffer, size_t size) {
    /* The picture on its way is from before the load: the next one shown is the loaded state's. */
    g_read.pendingCount = 0; /* their fences are deleted when the buffers are used again */
    return g.loaded && g.api.unserialize(buffer, size);
}

void gbaduo_set_cheats(const char* lines) {
    if (g.loaded) g.api.set_cheats(lines);
}

void* gbaduo_disc_open(const char* path) {
    return g.loaded ? g.api.disc_open(path) : NULL;
}

bool gbaduo_disc_read(void* disc, uint32_t sector, void* out) {
    return g.loaded && g.api.disc_read(disc, sector, out);
}

void gbaduo_disc_close(void* disc) {
    if (g.loaded) g.api.disc_close(disc);
}

/* ---- bus.h backend ------------------------------------------------------------------------- */

int gbaduo_bus_platform(void) {
    return g.loaded ? GBADUO_BUS_PSP : GBADUO_BUS_NONE;
}

/* Main memory where the CPU sees it: 0x08000000, uncached at 0x48000000, and in kernel mode at 0x88000000. */
static uint8_t* bus_bytes(uint32_t address, uint32_t bytes) {
    size_t size = 0;
    uint8_t* memory = ram(&size);
    uint32_t physical = address & 0x3FFFFFFFu;
    if (!memory || physical < RAM_BASE || physical - RAM_BASE + (size_t) bytes > size) return NULL;
    return memory + (physical - RAM_BASE);
}

uint8_t gbaduo_bus_read8(uint32_t address) {
    const uint8_t* p = bus_bytes(address, 1);
    return p ? *p : 0;
}

uint16_t gbaduo_bus_read16(uint32_t address) {
    uint16_t value = 0;
    const uint8_t* p = bus_bytes(address, 2);
    if (p) memcpy(&value, p, 2);
    return value;
}

uint32_t gbaduo_bus_read32(uint32_t address) {
    uint32_t value = 0;
    const uint8_t* p = bus_bytes(address, 4);
    if (p) memcpy(&value, p, 4);
    return value;
}

void gbaduo_bus_game_code(char out[GBADUO_GAME_CODE_SIZE]) {
    memset(out, 0, GBADUO_GAME_CODE_SIZE);
    if (g.loaded) snprintf(out, GBADUO_GAME_CODE_SIZE, "%s", g.gameCode);
}

uint32_t gbaduo_bus_crc32(void) {
    return g.loaded ? g.crc32 : 0;
}

void gbaduo_bus_write8(uint32_t address, uint8_t value) {
    uint8_t* p = bus_bytes(address, 1);
    if (p) *p = value;
}

/* ---- NativeCore ---------------------------------------------------------------------------- */

static void reset_state(void) {
    free(g.video);
    memset(&g, 0, sizeof(g));
    g.gl.display = EGL_NO_DISPLAY;
    g.gl.context = EGL_NO_CONTEXT;
    g.gl.surface = EGL_NO_SURFACE;
    g_audioInFrames = 0;
    g_audioPos = 0.0;
}

static void copy_jstring(JNIEnv* env, jstring value, char* out, size_t size) {
    out[0] = '\0';
    if (!value) return;
    const char* chars = (*env)->GetStringUTFChars(env, value, NULL);
    if (chars) {
        snprintf(out, size, "%s", chars);
        (*env)->ReleaseStringUTFChars(env, value, chars);
    }
}

/* Undoes a load that failed, or ends the game: whatever was started. */
static void take_down(bool coreInited, bool gameLoaded) {
    if (g.gl.fbo) glBindFramebuffer(GL_FRAMEBUFFER, g.gl.fbo);
    if (gameLoaded) {
        /* The context goes first, as in RetroArch: unload_game deletes what context_destroy uses. */
        if (g.hw.context_destroy) g.hw.context_destroy();
        g.api.unload_game();
    }
    if (coreInited) g.api.deinit();
    if (g.api.handle) dlclose(g.api.handle);
    egl_down();
    reset_state();
}

/* Runs the core until the game starts (it boots on the core's own thread meanwhile), so a state can be loaded and
 * memory read from the first frame on. False when it can't be run. */
static bool boot(void) {
    struct timespec start, now;
    clock_gettime(CLOCK_MONOTONIC, &start);
    for (;;) {
        glBindFramebuffer(GL_FRAMEBUFFER, g.gl.fbo);
        g.api.run();
        int state = g.api.boot_state();
        if (g.shutdown || state < 0) return false;
        if (state > 0) return true;
        clock_gettime(CLOCK_MONOTONIC, &now);
        if ((now.tv_sec - start.tv_sec) * 1000 + (now.tv_nsec - start.tv_nsec) / 1000000 > BOOT_TIMEOUT_MS) {
            LOGE("the game did not start in %d s", BOOT_TIMEOUT_MS / 1000);
            return false;
        }
        usleep(2000);
    }
}

/*
 * Starts the game at [gamePath] (.iso, .cso, .chd or .pbp). [memstick] is the memory stick's folder (saves are in its
 * PSP/SAVEDATA), [systemDir] the one that holds PPSSPP's own files, in PPSSPP/. [crc32] is the game's identity, which
 * packs and cheats match on.
 */
JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_loadFile(JNIEnv* env, jobject thiz, jstring gamePath, jstring memstick,
                                           jstring systemDir, jlong crc32) {
    if (g.loaded) return JNI_FALSE;
    reset_state();

    copy_jstring(env, gamePath, g.gamePath, sizeof(g.gamePath));
    copy_jstring(env, memstick, g.memstickDir, sizeof(g.memstickDir));
    copy_jstring(env, systemDir, g.systemDir, sizeof(g.systemDir));
    if (!g.gamePath[0] || !g.memstickDir[0]) {
        reset_state();
        return JNI_FALSE;
    }
    g.crc32 = (uint32_t) crc32;
    clear_cheat_files();

    g.video = calloc((size_t) VIDEO_MAX_W * VIDEO_MAX_H, sizeof(uint32_t));
    if (!g.video) {
        reset_state();
        return JNI_FALSE;
    }
    for (size_t i = 0; i < (size_t) FRAME_W * FRAME_H; i++) g.video[i] = 0xFF000000u;
    g.videoW = FRAME_W;
    g.videoH = FRAME_H;

    if (!egl_up() || !open_core(&g.api)) {
        take_down(false, false);
        return JNI_FALSE;
    }
    set_fixed_options();
    g.api.set_environment(environment);
    g.api.set_video_refresh(video_refresh);
    g.api.set_audio_sample(audio_sample);
    g.api.set_audio_sample_batch(audio_batch);
    g.api.set_input_poll(input_poll);
    g.api.set_input_state(input_state);
    g.api.init();

    struct retro_game_info game = {.path = g.gamePath, .data = NULL, .size = 0, .meta = NULL};
    if (!g.api.load_game(&game)) {
        LOGE("not a game the core can run: %s", g.gamePath);
        take_down(true, false);
        return JNI_FALSE;
    }
    if (!g.hasHw) {
        LOGE("the core didn't take OpenGL ES");
        take_down(true, true);
        return JNI_FALSE;
    }
    g.api.set_controller_port_device(0, RETRO_DEVICE_JOYPAD);

    struct retro_system_av_info av;
    memset(&av, 0, sizeof(av));
    g.api.get_system_av_info(&av);
    g.sampleRate = 44100.0;
    g.fps = 60.0 / 1.001;
    apply_av_info(&av);
    if (!fbo_up((int) av.geometry.max_width, (int) av.geometry.max_height)) {
        take_down(true, true);
        return JNI_FALSE;
    }
    if (g.hw.context_reset) g.hw.context_reset();
    if (!boot()) {
        LOGE("the core could not start %s", g.gamePath);
        take_down(true, true);
        return JNI_FALSE;
    }

    g.outRate = 48000.0;
    g.loaded = true;
    read_game_code();
    LOGI("loaded %s (%s, crc32 %08X), %.4f fps, %.0f Hz, %ux%u", g.gamePath, g.gameCode, g.crc32, g.fps,
         g.sampleRate, av.geometry.base_width, av.geometry.base_height);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_runFrame(JNIEnv* env, jobject thiz, jint keys) {
    if (!g.loaded) return;
    g.keys = (uint32_t) keys;
    g.presented = false;
    g.readThisRun = false;
    glBindFramebuffer(GL_FRAMEBUFFER, g.gl.fbo);
    g.api.run();
    /* A frame with no new picture: the one on its way is ready by now, show it. */
    if (!g.readThisRun) take_pending();
    g.skipReadback = false;
    g.frameCounter++;
}

/* Emu thread: the next runFrame isn't shown (a fast-forwarded frame), so its picture isn't read back. */
JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_skipNextReadback(JNIEnv* env, jobject thiz) {
    g.skipReadback = true;
}

/* Any thread: the stick at [x], [y] in -1..1, y down. The PSP has one: [stick] 0. */
JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_setAnalog(JNIEnv* env, jobject thiz, jint stick, jfloat x, jfloat y) {
    if (stick != 0) return;
    float fx = x < -1.0f ? -1.0f : x > 1.0f ? 1.0f : x;
    float fy = y < -1.0f ? -1.0f : y > 1.0f ? 1.0f : y;
    atomic_store(&g_analog[0], (int32_t) (fx * 32767.0f));
    atomic_store(&g_analog[1], (int32_t) (fy * 32767.0f));
}

/* Sets core option [key] (a ppsspp_* name); null [value] goes back to the core's default. Any thread. */
JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_setOption(JNIEnv* env, jobject thiz, jstring key, jstring value) {
    char k[64], v[64];
    copy_jstring(env, key, k, sizeof(k));
    copy_jstring(env, value, v, sizeof(v));
    if (!k[0]) return;
    pthread_mutex_lock(&g_optionsLock);
    struct Option* option = add_option(k);
    if (option) {
        if (value) {
            snprintf(option->value, sizeof(option->value), "%s", v);
            option->overridden = true;
        } else {
            option->overridden = false;
        }
        g_optionsChanged = true;
    }
    pthread_mutex_unlock(&g_optionsLock);
}

JNIEXPORT jdouble JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_frameRate(JNIEnv* env, jobject thiz) {
    return g.loaded ? g.fps : 0.0;
}

JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_discCount(JNIEnv* env, jobject thiz) {
    return g.loaded ? 1 : 0;
}

JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_discIndex(JNIEnv* env, jobject thiz) {
    return 0;
}

JNIEXPORT jstring JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_discLabel(JNIEnv* env, jobject thiz, jint index) {
    return NULL;
}

JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_setDisc(JNIEnv* env, jobject thiz, jint index) {
    return JNI_FALSE;
}

/* ---- picture and sound ---------------------------------------------------------------------- */

JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_setLayerDepth(JNIEnv* env, jobject thiz, jboolean on) {
    return JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_layerWorld(JNIEnv* env, jobject thiz, jintArray out) {
    jint xy[2] = {0, 0};
    (*env)->SetIntArrayRegion(env, out, 0, 2, xy);
}

JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_framePresented(JNIEnv* env, jobject thiz) {
    return g.presented ? JNI_TRUE : JNI_FALSE;
}

/* How many game frames ago the picture in videoBuffer was drawn (it comes back from the GPU a frame or more late):
 * the smoothing times each picture by when the game drew it, not by when it came back. */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_pictureAge(JNIEnv* env, jobject thiz) {
    if (g.frameCounter == 0 || g.videoFrame >= g.frameCounter) return 0;
    uint64_t age = g.frameCounter - 1 - g.videoFrame;
    return (jint) (age > 8 ? 8 : age);
}

/* A number that changes with each new picture put into videoBuffer: the same number means the same picture. */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_pictureSerial(JNIEnv* env, jobject thiz) {
    return (jint) g.pictureSerial;
}

JNIEXPORT jobject JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_videoBuffer(JNIEnv* env, jobject thiz) {
    if (!g.video) return NULL;
    return (*env)->NewDirectByteBuffer(env, g.video, (jlong) VIDEO_MAX_W * VIDEO_MAX_H * 4);
}

JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_frameWidth(JNIEnv* env, jobject thiz) {
    return g.loaded ? (jint) g.videoW : 0;
}

JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_frameHeight(JNIEnv* env, jobject thiz) {
    return g.loaded ? (jint) g.videoH : 0;
}

JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_setWide(JNIEnv* env, jobject thiz, jint width, jint height) {
    return g.loaded ? FRAME_W : 0;
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_setWideProbe(JNIEnv* env, jobject thiz, jint width, jint height) {}

JNIEXPORT jfloat JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_wideCoverage(JNIEnv* env, jobject thiz) {
    return 0.0f;
}

JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_wideShown(JNIEnv* env, jobject thiz) {
    return JNI_FALSE;
}

JNIEXPORT jfloat JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_wideMatch(JNIEnv* env, jobject thiz) {
    return 0.0f;
}

JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_videoWidth(JNIEnv* env, jobject thiz) {
    return g.loaded ? FRAME_W : 0;
}

JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_videoHeight(JNIEnv* env, jobject thiz) {
    return g.loaded ? FRAME_H : 0;
}

/* The thread the core runs the PSP on: it works alongside this one, so it counts for the performance hints. */
JNIEXPORT jintArray JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_workerThreads(JNIEnv* env, jobject thiz) {
    jint ids[4];
    int count = 0;
    DIR* dir = g.loaded ? opendir("/proc/self/task") : NULL;
    for (struct dirent* entry; dir && count < 4 && (entry = readdir(dir));) {
        char path[320], name[32] = "";
        snprintf(path, sizeof(path), "/proc/self/task/%s/comm", entry->d_name);
        FILE* file = entry->d_name[0] == '.' ? NULL : fopen(path, "r");
        if (!file) continue;
        if (fgets(name, sizeof(name), file) && strncmp(name, "EmuThread", 9) == 0) ids[count++] = atoi(entry->d_name);
        fclose(file);
    }
    if (dir) closedir(dir);
    jintArray result = (*env)->NewIntArray(env, count);
    if (result && count) (*env)->SetIntArrayRegion(env, result, 0, count, ids);
    return result;
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_setAudioRate(JNIEnv* env, jobject thiz, jdouble rate) {
    if (rate < 8000.0 || rate > 192000.0) return;
    g.outRate = rate;
}

#define AUDIO_MAX_FRAMES 4096
static short g_audioScratch[AUDIO_MAX_FRAMES * 2];

JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_audio(JNIEnv* env, jobject thiz, jshortArray out) {
    if (!g.loaded || g.outRate <= 0.0) return 0;
    jsize capacity = (*env)->GetArrayLength(env, out);
    int maxFrames = capacity / 2;
    if (maxFrames > AUDIO_MAX_FRAMES) maxFrames = AUDIO_MAX_FRAMES;
    double step = g.sampleRate / g.outRate;
    int produced = 0;
    while (produced < maxFrames) {
        int i = (int) g_audioPos;
        if (i + 1 >= g_audioInFrames) break;
        double f = g_audioPos - i;
        const int16_t* a = g_audioIn + i * 2;
        const int16_t* b = a + 2;
        g_audioScratch[produced * 2] = (short) (a[0] + (b[0] - a[0]) * f);
        g_audioScratch[produced * 2 + 1] = (short) (a[1] + (b[1] - a[1]) * f);
        produced++;
        g_audioPos += step;
    }
    int used = (int) g_audioPos;
    if (used > g_audioInFrames) used = g_audioInFrames;
    if (used > 0) {
        memmove(g_audioIn, g_audioIn + used * 2, (size_t) (g_audioInFrames - used) * 2 * sizeof(int16_t));
        g_audioInFrames -= used;
        g_audioPos -= used;
    }
    if (produced > 0) (*env)->SetShortArrayRegion(env, out, 0, produced * 2, g_audioScratch);
    return produced;
}

/*
 * A save state on disk: this header, then the core's state (the PSP's whole memory, 40 MB and more) packed with zstd,
 * a few MB for most games.
 */
struct StateHeader {
    char magic[8];
    uint64_t size; /* of the state, unpacked */
};
static const char STATE_MAGIC[8] = {'V', 'D', 'P', 'P', 'S', 'P', 'Z', '1'};
#define STATE_MAX (256u * 1024 * 1024)

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_reset(JNIEnv* env, jobject thiz) {
    if (g.loaded) g.api.reset();
}

/* Writes the save the game made just now, without waiting for the next look at it. For a paused game, whose save is about to be copied. */
JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_flushSave(JNIEnv* env, jobject thiz) {
    /* The core writes its files as the game saves. */
}

JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_saveState(JNIEnv* env, jobject thiz, jstring path) {
    size_t size = gbaduo_state_size();
    if (!size || size > STATE_MAX) return JNI_FALSE;
    size_t room = g.api.pack_bound(size);
    /* Zeroed: the core's state is shorter than the size it asks for, and what is left over should pack to nothing. */
    void* state = calloc(1, size);
    uint8_t* packed = malloc(sizeof(struct StateHeader) + room);
    bool ok = false;
    if (state && packed && gbaduo_state_save(state, size)) {
        struct StateHeader header = {.size = size};
        memcpy(header.magic, STATE_MAGIC, sizeof(header.magic));
        memcpy(packed, &header, sizeof(header));
        size_t n = g.api.pack(packed + sizeof(header), room, state, size);
        char file[1100];
        copy_jstring(env, path, file, sizeof(file));
        FILE* out = n && file[0] ? fopen(file, "wb") : NULL;
        if (out) {
            ok = fwrite(packed, 1, sizeof(header) + n, out) == sizeof(header) + n;
            ok = fclose(out) == 0 && ok;
        }
    }
    free(state);
    free(packed);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_loadState(JNIEnv* env, jobject thiz, jstring path) {
    if (!g.loaded) return JNI_FALSE;
    char name[1100];
    copy_jstring(env, path, name, sizeof(name));
    FILE* file = name[0] ? fopen(name, "rb") : NULL;
    if (!file) return JNI_FALSE;
    bool ok = false;
    struct StateHeader header;
    struct stat st;
    if (fread(&header, 1, sizeof(header), file) == sizeof(header) && memcmp(header.magic, STATE_MAGIC, sizeof(header.magic)) == 0 &&
        header.size > 0 && header.size <= STATE_MAX && fstat(fileno(file), &st) == 0 && st.st_size > (off_t) sizeof(header)) {
        size_t length = (size_t) st.st_size - sizeof(header);
        void* packed = malloc(length);
        void* state = malloc((size_t) header.size);
        if (packed && state && fread(packed, 1, length, file) == length &&
            g.api.unpack(state, (size_t) header.size, packed, length) == header.size) {
            ok = gbaduo_state_load(state, (size_t) header.size);
        }
        free(packed);
        free(state);
    }
    fclose(file);
    return ok ? JNI_TRUE : JNI_FALSE;
}

/* The game's DISC_ID, "ULUS-10041" (what PSP pack manifests match on); "" when unknown. */
JNIEXPORT jstring JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_gameCode(JNIEnv* env, jobject thiz) {
    return (*env)->NewStringUTF(env, g.loaded ? g.gameCode : "");
}

JNIEXPORT jlong JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_crc32(JNIEnv* env, jobject thiz) {
    return (jlong) gbaduo_bus_crc32();
}

JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_rawRead8(JNIEnv* env, jobject thiz, jlong address) {
    return (jint) gbaduo_bus_read8((uint32_t) address);
}

JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_rawRead16(JNIEnv* env, jobject thiz, jlong address) {
    return (jint) gbaduo_bus_read16((uint32_t) address);
}

JNIEXPORT jlong JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_rawRead32(JNIEnv* env, jobject thiz, jlong address) {
    return (jlong) gbaduo_bus_read32((uint32_t) address);
}

JNIEXPORT jlong JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_frameCounter(JNIEnv* env, jobject thiz) {
    return (jlong) g.frameCounter;
}

/* A copy of main memory from 0x08000000, for the debug tools. */
JNIEXPORT jbyteArray JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_readRam(JNIEnv* env, jobject thiz, jlong address, jint length) {
    if (!g.loaded) {
        (*env)->ThrowNew(env, (*env)->FindClass(env, "java/lang/IllegalStateException"), "No PSP game loaded");
        return NULL;
    }
    const uint8_t* bytes = length > 0 && address >= 0 && address <= UINT32_MAX ? bus_bytes((uint32_t) address, (uint32_t) length) : NULL;
    if (!bytes) {
        (*env)->ThrowNew(env, (*env)->FindClass(env, "java/lang/IllegalArgumentException"), "Invalid PSP RAM range");
        return NULL;
    }
    jbyteArray result = (*env)->NewByteArray(env, length);
    if (result) (*env)->SetByteArrayRegion(env, result, 0, length, (const jbyte*) bytes);
    return result;
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_unload(JNIEnv* env, jobject thiz) {
    if (g.loaded) take_down(true, true);
}

/* Whether the PSP core library is there and speaks this libretro API. */
JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_selfTest(JNIEnv* env, jobject thiz) {
    if (g.loaded) return JNI_TRUE;
    struct LibretroApi api;
    if (!open_core(&api)) return JNI_FALSE;
    dlclose(api.handle);
    return JNI_TRUE;
}
