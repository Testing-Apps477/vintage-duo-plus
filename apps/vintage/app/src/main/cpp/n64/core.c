// The emulator core behind NativeCore: a small libretro frontend around Mupen64Plus-Next (engine/mupen64plus),
// which is built as its own shared library (libmupen64plus_next.so, by the :n64core module) and opened with
// dlopen, the way RetroArch loads cores.
//
// One game at a time, process-global. Every NativeCore call that touches the core runs on the emu thread,
// between frames, except setOption and setAnalog, which any thread may call.
//
// The core draws with GLideN64, on OpenGL ES 3. It gets this thread's own EGL context (a small off-screen
// surface, as the DS's OpenGL renderer does) and draws each frame into a framebuffer object of ours, which is
// read back into videoBuffer as RGBA8888 after the frame (the app's game view draws it in its own context, like
// every other console's picture). The picture is laid out as a 320x240 game at 4:3 (FRAME_W x FRAME_H); the
// frame itself is drawn at the resolution chosen in N64 settings (640x480 by default).
//
// The cartridge is read whole from the path the app hands over (RomMount) and kept: the core copies it, and
// RetroAchievements hashes it (any byte order: .z64, .v64, .n64).

#include <jni.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <errno.h>
#include <unistd.h>
#include <sys/stat.h>
#include <android/log.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <zlib.h>

#include "libretro.h"

#include "bus.h"
#include "core_api.h"
#include "script.h"
#include "wide.h"
#include "vulkan.h"
#include "widescreen.h"

#define LOG_TAG "N64DuoCore"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#define CORE_LIBRARY "libmupen64plus_next.so"

#define FRAME_W GBADUO_FRAME_W
#define FRAME_H GBADUO_FRAME_H
/* The largest picture read back: N64 settings offer up to 1920x1440. */
#define VIDEO_MAX_W 2560
#define VIDEO_MAX_H 1920

/* RDRAM: 4 MB, 8 MB with the Expansion Pak (which the core always fits). */
#define RAM_MAX 0x800000u

/* Where RDRAM is in a save state (savestates_save_m64p: what comes before it has a fixed size). */
#define STATE_RAM 0x1BC

/* The save memory (EEPROM, SRAM, FlashRAM and controller paks in one block, as RetroArch's .srm) is compared with
 * what's on disk this often and written when the game changed it. */
#define SAVE_FLUSH_FRAMES 60

#define AUDIO_IN_CAP 16384 /* stereo frames waiting to be resampled */

#define MAX_OPTIONS 192

#define CAMERA_VALUES 22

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
    void (*cheat_reset)(void);
    void (*cheat_set)(unsigned, bool, const char*);
    bool (*load_game)(const struct retro_game_info*);
    void (*unload_game)(void);
    void* (*get_memory_data)(unsigned);
    size_t (*get_memory_size)(unsigned);
    uint32_t (*frame_camera)(float*);   /* ours, in GLideN64 (may be missing): see FrameCamera.h */
    uint32_t (*frame_changes)(void);    /* ours, in GLideN64 (may be missing): see FrameCamera.h */
    void (*cheat_undo)(unsigned);       /* ours (may be missing): see n64core/jni/cheats/CheatUndo.c */
    void (*code_changed)(uint32_t, uint32_t); /* the same */
    int (*starting)(void);              /* the same */
    void (*wide_2d)(int);               /* the same: see Wide2D.h */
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
    struct Gl gl;
    uint32_t* video;              /* videoW x videoH, rows packed, RGBA8888; room for VIDEO_MAX_W x VIDEO_MAX_H */
    unsigned videoW, videoH;      /* the last frame's size */
    uint8_t* rom;                 /* the cartridge as the file has it */
    size_t romSize;
    uint32_t crc32;
    char gameCode[8];             /* "CZLE" (the header's game id), or empty */
    char gamePath[1024];
    char savePath[1024];
    char systemDir[1024];
    char saveDir[1024];
    uint8_t* sramShadow;
    size_t sramSize;
    unsigned framesSinceFlush;
    uint64_t frameCounter;
    uint32_t keys;
    double sampleRate;
    double fps;
    double outRate;
    bool presented;               /* the last runFrame put a new picture in [video] */
    bool skipReadback;            /* the next frame isn't shown: don't read its picture back */
    bool readThisRun;             /* the last retro_run started a picture's copy back */
    bool vulkan;                  /* ParaLLEl-RDP on Vulkan (as Gopher64), not GLideN64 on OpenGL ES */
    float videoCamera[CAMERA_VALUES]; /* the camera [video] was drawn with (GLideN64 only), when videoCameraSerial != 0 */
    uint32_t videoCameraSerial;
    uint32_t pictureSerial;       /* counts the pictures put into g.video */
    uint64_t videoFrame;          /* the game frame (g.frameCounter) the picture in g.video was drawn in */
    uint32_t lastChanges;         /* GLideN64's change count at the last picture read back (see FrameCamera.h) */
    bool haveChanges;             /* lastChanges holds one: false after a state is loaded, so the next picture is read */
    const struct retro_hw_render_context_negotiation_interface_vulkan* negotiation;
};

static struct CoreState g;

/* The sticks, -32767..32767 per axis (y down); any thread writes them, the core reads them in retro_run. */
static _Atomic int32_t g_analog[2][2];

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

/* What this app always wants, whatever the core's defaults: GLideN64 on this thread (the threaded renderer needs
 * a frontend that waits on its threads), the dynarec, and duplicate frames reported as such. Set before the core
 * lists its options, so they count as the app's. */
static void set_fixed_option(const char* key, const char* value) {
    pthread_mutex_lock(&g_optionsLock);
    struct Option* option = add_option(key);
    if (option) {
        snprintf(option->value, sizeof(option->value), "%s", value);
        option->overridden = true;
    }
    pthread_mutex_unlock(&g_optionsLock);
}

/* The renderer is the app's choice (N64Settings): ParaLLEl-RDP needs the RSP run as it is (LLE), GLideN64 the
 * high-level one. GLideN64 unless the app asked for ParaLLEl. */
static void set_fixed_options(void) {
    pthread_mutex_lock(&g_optionsLock);
    struct Option* rdp = find_option("mupen64plus-rdp-plugin");
    bool parallel = rdp && rdp->overridden && strcmp(rdp->value, "parallel") == 0;
    pthread_mutex_unlock(&g_optionsLock);
    set_fixed_option("mupen64plus-rdp-plugin", parallel ? "parallel" : "gliden64");
    set_fixed_option("mupen64plus-rsp-plugin", parallel ? "parallel" : "hle");
    set_fixed_option("mupen64plus-ThreadedRenderer", "False");
    set_fixed_option("mupen64plus-FrameDuping", "True");
    set_fixed_option("mupen64plus-cpucore", "dynamic_recompiler");
    set_fixed_option("mupen64plus-aspect", "4:3");
    set_fixed_option("mupen64plus-EnableShadersStorage", "True");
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

/* The framebuffer the core draws its frames into ([width] x [height], with depth and stencil, as it asks). */
static bool fbo_up(int width, int height) {
    if (width < 1) width = 640;
    if (height < 1) height = 480;
    if (width > VIDEO_MAX_W) width = VIDEO_MAX_W;
    if (height > VIDEO_MAX_H) height = VIDEO_MAX_H;
    fbo_free();
    glGenTextures(1, &g.gl.color);
    glBindTexture(GL_TEXTURE_2D, g.gl.color);
    glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA8, width, height);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
    glGenRenderbuffers(1, &g.gl.depth);
    glBindRenderbuffer(GL_RENDERBUFFER, g.gl.depth);
    glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8, width, height);
    glGenFramebuffers(1, &g.gl.fbo);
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
 * The pictures come back from the GPU without the emu thread waiting on it: each new frame is copied into one of
 * three pixel buffers on the GPU's own time, and the newest copy that is done is taken into [g.video]. The core runs
 * on while the GPU draws, as Gopher64 does; the picture shows a game frame or two later. Waiting for each frame
 * (glReadPixels into memory) used to hold the emu thread for the whole of the GPU's drawing, every frame; waiting for
 * the frame before (two buffers) still held it whenever the GPU was busy (frame smoothing shares it), and the sound
 * ran dry. Now it waits only when all three copies are still on their way.
 */
#define READ_SLOTS 3
static struct {
    GLuint pbo[READ_SLOTS];
    size_t size[READ_SLOTS];
    GLsync fence[READ_SLOTS];
    unsigned w[READ_SLOTS], h[READ_SLOTS];
    float camera[READ_SLOTS][CAMERA_VALUES]; /* the camera each picture was drawn with, travelling with it */
    uint32_t cameraSerial[READ_SLOTS];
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

/* The newest picture whose copy is done, into [g.video] (older done ones are skipped); with [wait], the oldest one on
 * its way is waited for first. The framebuffer has its first row at the bottom (the core asks for bottom_left_origin),
 * so rows are flipped on the way; alpha is made opaque. */
static void take_pending_wait(bool wait) {
    if (g.vulkan) {
        unsigned w = 0, h = 0;
        if (g.video && n64vk_take(g.video, VIDEO_MAX_W, VIDEO_MAX_H, &w, &h)) {
            g.videoW = w;
            g.videoH = h;
            g.presented = true;
            g.pictureSerial++;
        }
        return;
    }
    // Oldest first, one at a time: since repeated pictures aren't read back, each one is a new game frame, and
    // skipping one (taking only the newest when two were done) showed as the game jumping ahead. Only when two or more
    // are still queued behind it (the GPU fell behind) is a done one passed over, so the picture doesn't stay late.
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
        for (unsigned y = 0; y < height; y++) {
            const uint32_t* row = in + (size_t) (height - 1 - y) * width;
            uint32_t* out = g.video + (size_t) y * width;
            for (unsigned x = 0; x < width; x++) out[x] = row[x] | 0xFF000000u;
        }
        glUnmapBuffer(GL_PIXEL_PACK_BUFFER);
        g.videoW = width;
        g.videoH = height;
        g.presented = true;
        g.pictureSerial++;
        g.videoFrame = g_read.frame[i];
        memcpy(g.videoCamera, g_read.camera[i], sizeof(g.videoCamera));
        g.videoCameraSerial = g_read.cameraSerial[i];
    }
    glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
}

static void take_pending(void) { take_pending_wait(false); }

#ifdef VDP_DESKTOP_GL
/*
 * A PC's GPU is mostly done with a frame a few milliseconds after the core: then its picture is taken in the same run,
 * not with the next one, and shows a frame (17 ms) sooner after the button that caused it. When an older picture was taken
 * in this run it would be skipped for that, which shows, so only after [SOON_STREAK] such frames in a row.
 */
#define SOON_NANOS 4000000ull
#define SOON_STREAK 60
static void take_soon(void) {
    static int streak;
    if (!g.readThisRun || g.skipReadback) return;
    bool done;
    if (g.vulkan) {
        done = n64vk_ready(SOON_NANOS);
    } else {
        if (g_read.pendingCount == 0) return;
        GLsync newest = g_read.fence[g_read.pending[g_read.pendingCount - 1]];
        GLenum r = newest ? glClientWaitSync(newest, GL_SYNC_FLUSH_COMMANDS_BIT, SOON_NANOS) : GL_ALREADY_SIGNALED;
        done = r == GL_ALREADY_SIGNALED || r == GL_CONDITION_SATISFIED;
    }
    streak = done ? streak + 1 : 0;
    if (!done || (g.presented && streak < SOON_STREAK)) return;
    streak = 0;
    /* The GPU works in order: the ones before the newest are done as well. */
    do take_pending(); while (!g.vulkan && g_read.pendingCount > 0);
}
#endif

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
    g_read.cameraSerial[i] = g.api.frame_camera ? g.api.frame_camera(g_read.camera[i]) : 0;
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
    __android_log_print(priority, "mupen64plus", "%s", line);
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
        if (hw->context_type == RETRO_HW_CONTEXT_VULKAN) {
            g.hw = *hw;
            g.hasHw = true;
            g.vulkan = true;
            return true;
        }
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
    case RETRO_ENVIRONMENT_SET_HW_RENDER_CONTEXT_NEGOTIATION_INTERFACE: {
        const struct retro_hw_render_context_negotiation_interface* n = data;
        if (!n || n->interface_type != RETRO_HW_RENDER_CONTEXT_NEGOTIATION_INTERFACE_VULKAN) return false;
        g.negotiation = data;
        return true;
    }
    case RETRO_ENVIRONMENT_GET_HW_RENDER_INTERFACE: {
        const struct retro_hw_render_interface_vulkan* vulkan = n64vk_interface();
        if (!g.vulkan || !vulkan) return false;
        *(const struct retro_hw_render_interface**) data = (const struct retro_hw_render_interface*) vulkan;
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
        *(const char**) data = g.saveDir[0] ? g.saveDir : NULL;
        return g.saveDir[0] != '\0';
    case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS:
        return true;
    case RETRO_ENVIRONMENT_GET_CAN_DUPE:
        *(bool*) data = true;
        return true;
    case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO:
        apply_av_info((const struct retro_system_av_info*) data);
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
    case RETRO_ENVIRONMENT_SET_SUBSYSTEM_INFO:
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
    if (!data || width == 0 || height == 0) return; /* a duplicate frame: keep the last one */
    if (data != RETRO_HW_FRAME_BUFFER_VALID) return; /* a hardware renderer only */
    if (g.vulkan) {
        /* The last picture's copy is done by now; this one's starts, and is taken next frame. */
        take_pending();
        bool copied = !g.skipReadback && n64vk_frame(width, height);
        n64vk_advance(copied);
        if (g.skipReadback) g.presented = true;
        g.readThisRun = true;
        return;
    }
    if (g.skipReadback) {
        g.presented = true; /* not shown (fast-forward), but a picture all the same */
        return;
    }
    // A 20 fps game shows each picture for three VIs: the repeats are the same picture, so they aren't read back again
    // (two copies out of three saved: the read, the flip, the copy to the screen and its upload).
    if (g.api.frame_changes) {
        uint32_t changes = g.api.frame_changes();
        if (g.haveChanges && changes == g.lastChanges) return; /* the copies on their way are taken after the run */
        g.lastChanges = changes;
        g.haveChanges = true;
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

/*
 * GbaKeys bit for each RETRO_DEVICE_ID_JOYPAD_* id, as Mupen64Plus-Next reads the RetroPad by default:
 * B is the N64's A, Y its B, Select L, R2 R, L2 Z, and A, X, L, R the C buttons (down, up, left, right).
 * The app's own N64 bits: A, B, L, R, START, the D-pad, L2 = Z, X = C-up, Y = C-left, L3 = C-down, R3 = C-right.
 */
#define JOYPAD_IDS 16
static const uint32_t JOYPAD_BITS[JOYPAD_IDS] = {
    GBADUO_KEY_A,     /* B      -> A */
    GBADUO_KEY_B,     /* Y      -> B */
    GBADUO_KEY_L,     /* SELECT -> L */
    GBADUO_KEY_START, /* START */
    GBADUO_KEY_UP, GBADUO_KEY_DOWN, GBADUO_KEY_LEFT, GBADUO_KEY_RIGHT,
    GBADUO_KEY_L3,    /* A      -> C-down */
    GBADUO_KEY_X,     /* X      -> C-up */
    GBADUO_KEY_Y,     /* L      -> C-left */
    GBADUO_KEY_R3,    /* R      -> C-right */
    GBADUO_KEY_L2,    /* L2     -> Z */
    GBADUO_KEY_R,     /* R2     -> R */
    0, 0,
};

static int16_t input_state(unsigned port, unsigned device, unsigned index, unsigned id) {
    if (port != 0) return 0;
    unsigned type = device & RETRO_DEVICE_MASK;
    if (type == RETRO_DEVICE_ANALOG) {
        if (index > RETRO_DEVICE_INDEX_ANALOG_RIGHT || id > RETRO_DEVICE_ID_ANALOG_Y) return 0;
        return (int16_t) atomic_load(&g_analog[index][id]);
    }
    if (type != RETRO_DEVICE_JOYPAD) return 0;
    if (id == RETRO_DEVICE_ID_JOYPAD_MASK) {
        int16_t mask = 0;
        for (unsigned i = 0; i < JOYPAD_IDS; i++) {
            if (JOYPAD_BITS[i] && (g.keys & JOYPAD_BITS[i])) mask |= (int16_t) (1 << i);
        }
        return mask;
    }
    return id < JOYPAD_IDS && JOYPAD_BITS[id] && (g.keys & JOYPAD_BITS[id]) ? 1 : 0;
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
    SYM(cheat_reset, "retro_cheat_reset");
    SYM(cheat_set, "retro_cheat_set");
    SYM(load_game, "retro_load_game");
    SYM(unload_game, "retro_unload_game");
    SYM(get_memory_data, "retro_get_memory_data");
    SYM(get_memory_size, "retro_get_memory_size");
    *(void**) (&api->frame_camera) = dlsym(api->handle, "retro_gbaduo_frame_camera");
    *(void**) (&api->frame_changes) = dlsym(api->handle, "retro_gbaduo_frame_changes");
    *(void**) (&api->cheat_undo) = dlsym(api->handle, "retro_gbaduo_cheat_undo");
    *(void**) (&api->code_changed) = dlsym(api->handle, "retro_gbaduo_code_changed");
    *(void**) (&api->starting) = dlsym(api->handle, "retro_gbaduo_starting");
    *(void**) (&api->wide_2d) = dlsym(api->handle, "retro_gbaduo_wide_2d");
#undef SYM
    if (api->api_version() != RETRO_API_VERSION) {
        LOGE("libretro API %u, expected %u", api->api_version(), RETRO_API_VERSION);
        dlclose(api->handle);
        api->handle = NULL;
        return false;
    }
    return true;
}

static void* sram(size_t* size) {
    if (!g.loaded) { *size = 0; return NULL; }
    void* data = g.api.get_memory_data(RETRO_MEMORY_SAVE_RAM);
    *size = data ? g.api.get_memory_size(RETRO_MEMORY_SAVE_RAM) : 0;
    return *size ? data : NULL;
}

/* RDRAM as the core keeps it: 32-bit words in this CPU's (little-endian) order, so byte n of the N64's memory is at n ^ 3. */
static uint8_t* ram(size_t* size) {
    if (!g.loaded) return NULL;
    size_t n = g.api.get_memory_size(RETRO_MEMORY_SYSTEM_RAM);
    if (n > RAM_MAX) n = RAM_MAX;
    if (size) *size = n;
    return n ? (uint8_t*) g.api.get_memory_data(RETRO_MEMORY_SYSTEM_RAM) : NULL;
}

static void read_save_file(void) {
    size_t size = 0;
    uint8_t* data = sram(&size);
    if (!data) return;
    FILE* file = fopen(g.savePath, "rb");
    if (file) {
        size_t n = fread(data, 1, size, file);
        fclose(file);
        if (n < size) LOGI("save file has %zu of %zu bytes", n, size);
    }
    g.sramShadow = malloc(size);
    if (g.sramShadow) {
        memcpy(g.sramShadow, data, size);
        g.sramSize = size;
    }
}

static void flush_save(bool force) {
    size_t size = 0;
    uint8_t* data = sram(&size);
    if (!data || !g.sramShadow || size != g.sramSize) return;
    if (!force && memcmp(data, g.sramShadow, size) == 0) return;
    char partial[1100];
    snprintf(partial, sizeof(partial), "%s.part", g.savePath);
    FILE* file = fopen(partial, "wb");
    if (!file) {
        LOGE("cannot write %s", partial);
        return;
    }
    bool ok = fwrite(data, 1, size, file) == size;
    ok = fclose(file) == 0 && ok;
    if (ok && rename(partial, g.savePath) == 0) {
        memcpy(g.sramShadow, data, size);
    } else {
        remove(partial);
        LOGE("save file not written");
    }
}

/* The cartridge header's game id (bytes 0x3B-0x3E: "CZLE" for Ocarina of Time USA), whatever the file's byte order. */
static void read_game_code(void) {
    g.gameCode[0] = '\0';
    if (g.romSize < 0x40) return;
    uint8_t header[0x40];
    uint32_t magic = ((uint32_t) g.rom[0] << 24) | ((uint32_t) g.rom[1] << 16) | ((uint32_t) g.rom[2] << 8) | g.rom[3];
    for (size_t i = 0; i < sizeof(header); i++) {
        size_t from = i;
        if (magic == 0x37804012u) from = i ^ 1;      /* .v64: byte-swapped */
        else if (magic == 0x40123780u) from = i ^ 3; /* .n64: little-endian words */
        header[i] = g.rom[from];
    }
    for (int i = 0; i < 4; i++) {
        uint8_t c = header[0x3B + i];
        g.gameCode[i] = (c >= 0x20 && c < 0x7F) ? (char) c : '?';
    }
    g.gameCode[4] = '\0';
}

/*
 * A ROM from the library is open as a document descriptor and named "/proc/self/fd/N" (see RomMount). Android's
 * storage refuses to open that name again, so it is read through the descriptor itself, by position.
 */
static bool read_descriptor(int fd) {
    struct stat st;
    if (fstat(fd, &st) != 0 || st.st_size <= 0 || st.st_size > 0x10000000L) return false;
    size_t size = (size_t) st.st_size;
    g.rom = malloc(size);
    if (!g.rom) return false;
    size_t done = 0;
    while (done < size) {
        ssize_t n = pread(fd, g.rom + done, size - done, (off_t) done);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) break;
        done += (size_t) n;
    }
    if (done != size) {
        free(g.rom);
        g.rom = NULL;
        return false;
    }
    g.romSize = size;
    return true;
}

static bool read_rom(const char* path) {
    static const char fdPrefix[] = "/proc/self/fd/";
    if (strncmp(path, fdPrefix, sizeof(fdPrefix) - 1) == 0) {
        int fd = atoi(path + sizeof(fdPrefix) - 1);
        if (fd >= 0 && read_descriptor(fd)) return true;
        LOGE("cannot read descriptor %d: %s", fd, strerror(errno));
        return false;
    }
    FILE* file = fopen(path, "rb");
    if (!file) {
        LOGE("cannot open %s", path);
        return false;
    }
    bool ok = false;
    if (fseek(file, 0, SEEK_END) == 0) {
        long length = ftell(file);
        if (length > 0 && length <= 0x10000000L && fseek(file, 0, SEEK_SET) == 0) {
            g.rom = malloc((size_t) length);
            if (g.rom && fread(g.rom, 1, (size_t) length, file) == (size_t) length) {
                g.romSize = (size_t) length;
                ok = true;
            }
        }
    }
    fclose(file);
    if (!ok) {
        free(g.rom);
        g.rom = NULL;
        g.romSize = 0;
    }
    return ok;
}

/* ---- core_api.h: what rewind, cheats and achievements use ---------------------------------- */

bool gbaduo_core_loaded(void) {
    return g.loaded;
}

const void* gbaduo_rom(size_t* size) {
    if (size) *size = g.loaded ? g.romSize : 0;
    return g.loaded ? g.rom : NULL;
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
    if (!g.loaded || !g.api.serialize(buffer, size)) return false;
    if (size >= STATE_RAM + RAM_MAX) widescreen_clean((uint8_t*) buffer + STATE_RAM, RAM_MAX);
    return true;
}

bool gbaduo_state_load(const void* buffer, size_t size) {
    /* The picture on its way is from before the load: the next one shown is the loaded state's. */
    g_read.pendingCount = 0; /* their fences are deleted when the buffers are used again */
    n64vk_drop_pending();
    g.haveChanges = false;
    return g.loaded && g.api.unserialize(buffer, size);
}

void gbaduo_cheats_reset(void) {
    if (g.loaded) g.api.cheat_reset();
}

void gbaduo_cheat_set(unsigned index, bool enabled, const char* code) {
    if (g.loaded && code && code[0]) g.api.cheat_set(index, enabled, code);
}

void gbaduo_cheat_undo(unsigned index) {
    if (g.loaded && g.api.cheat_undo) g.api.cheat_undo(index);
}

bool gbaduo_can_change_code(void) {
    return g.loaded && g.api.code_changed;
}

void gbaduo_code_changed(uint32_t address, uint32_t bytes) {
    if (g.loaded && g.api.code_changed) g.api.code_changed(address, bytes);
}

bool gbaduo_starting(void) {
    return g.loaded && g.api.starting && g.api.starting();
}

void gbaduo_wide_2d(bool on) {
    if (g.loaded && g.api.wide_2d) g.api.wide_2d(on);
}

/* ---- bus.h backend ------------------------------------------------------------------------- */

int gbaduo_bus_platform(void) {
    return g.loaded ? GBADUO_BUS_N64 : GBADUO_BUS_NONE;
}

/*
 * RDRAM at the addresses the CPU uses for it, 0x80000000 (KSEG0) and 0xA0000000 (KSEG1), and at its physical
 * address 0x000000-0x7FFFFF. Bytes come in the N64's own order: the core keeps the memory as little-endian words.
 */
static uint8_t* bus_byte(uint32_t address) {
    if (!g.loaded) return NULL;
    uint32_t segment = address & 0xE0000000u;
    if (segment != 0 && segment != 0x80000000u && segment != 0xA0000000u) return NULL;
    uint32_t physical = address & 0x1FFFFFFFu;
    size_t size = 0;
    uint8_t* memory = ram(&size);
    if (!memory || physical >= size) return NULL;
    return memory + (physical ^ 3u);
}

/*
 * The cartridge, read-only, where the N64 has it: 0xB0000000 (and physical 0x10000000). In big-endian order whatever
 * the file's.
 */
static uint8_t rom_byte(uint32_t offset) {
    if (!g.loaded || !g.rom || g.romSize < 4) return 0;
    uint32_t from = offset;
    if (g.rom[0] == 0x37) from ^= 1u;      /* .v64: byte-swapped */
    else if (g.rom[0] == 0x40) from ^= 3u; /* .n64: little-endian words */
    return from < g.romSize ? g.rom[from] : 0;
}

uint8_t gbaduo_bus_read8(uint32_t address) {
    if ((address & 0xF0000000u) == 0xB0000000u || (address & 0xF0000000u) == 0x10000000u) return rom_byte(address & 0x0FFFFFFFu);
    uint8_t* p = bus_byte(address);
    return p ? *p : 0;
}

/* Big-endian, as the N64 reads them. */
uint16_t gbaduo_bus_read16(uint32_t address) {
    return (uint16_t) ((gbaduo_bus_read8(address) << 8) | gbaduo_bus_read8(address + 1));
}

uint32_t gbaduo_bus_read32(uint32_t address) {
    return ((uint32_t) gbaduo_bus_read16(address) << 16) | gbaduo_bus_read16(address + 2);
}

void gbaduo_bus_game_code(char out[GBADUO_GAME_CODE_SIZE]) {
    memset(out, 0, GBADUO_GAME_CODE_SIZE);
    if (g.loaded) snprintf(out, GBADUO_GAME_CODE_SIZE, "%s", g.gameCode);
}

uint32_t gbaduo_bus_crc32(void) {
    return g.loaded ? g.crc32 : 0;
}

void gbaduo_bus_write8(uint32_t address, uint8_t value) {
    uint8_t* p = bus_byte(address);
    if (p) *p = value;
}

/* ---- NativeCore ---------------------------------------------------------------------------- */

static void reset_state(void) {
    free(g.video);
    free(g.sramShadow);
    free(g.rom);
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

static void close_core(void) {
    n64vk_down();
    dlclose(g.api.handle);
    egl_down();
    reset_state();
}

static void fail_load(bool coreInited) {
    if (coreInited) {
        g.api.deinit();
        close_core();
        return;
    }
    egl_down();
    reset_state();
}

/*
 * Starts the cartridge at [romPath] (.z64, .v64 or .n64), with its save memory at [savePath] and the core's
 * files (its mupen64plus.ini, GLideN64's shader cache) in [systemDir]. [crc32] is the ROM's identity (0: worked
 * out here, over the file as it is), which packs and cheats match on.
 */
JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_loadFile(JNIEnv* env, jobject thiz, jstring romPath, jstring savePath,
                                           jstring systemDir, jlong crc32) {
    if (g.loaded) return JNI_FALSE;
    reset_state();

    copy_jstring(env, romPath, g.gamePath, sizeof(g.gamePath));
    copy_jstring(env, savePath, g.savePath, sizeof(g.savePath));
    copy_jstring(env, systemDir, g.systemDir, sizeof(g.systemDir));
    snprintf(g.saveDir, sizeof(g.saveDir), "%s", g.savePath);
    char* slash = strrchr(g.saveDir, '/');
    if (slash) *slash = '\0'; else g.saveDir[0] = '\0';
    if (!g.gamePath[0] || !read_rom(g.gamePath)) {
        reset_state();
        return JNI_FALSE;
    }
    g.crc32 = crc32 ? (uint32_t) crc32 : (uint32_t) crc32_z(0L, g.rom, g.romSize);
    read_game_code();

    g.video = calloc((size_t) VIDEO_MAX_W * VIDEO_MAX_H, sizeof(uint32_t));
    if (!g.video) {
        reset_state();
        return JNI_FALSE;
    }
    for (size_t i = 0; i < (size_t) FRAME_W * 2 * FRAME_H * 2; i++) g.video[i] = 0xFF000000u;
    g.videoW = FRAME_W * 2;
    g.videoH = FRAME_H * 2;

    if (!egl_up()) {
        fail_load(false);
        return JNI_FALSE;
    }
    if (!open_core(&g.api)) {
        fail_load(false);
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

    struct retro_game_info game = {
        .path = g.gamePath,
        .data = g.rom,
        .size = g.romSize,
        .meta = NULL,
    };
    if (!g.api.load_game(&game) || !g.hasHw) {
        LOGE("not a cartridge the core can run: %s", g.gamePath);
        fail_load(true);
        return JNI_FALSE;
    }
    g.api.set_controller_port_device(0, RETRO_DEVICE_JOYPAD);

    struct retro_system_av_info av;
    memset(&av, 0, sizeof(av));
    g.api.get_system_av_info(&av);
    g.sampleRate = 44100.0;
    g.fps = 60.0;
    apply_av_info(&av);
    int fboW = (int) (av.geometry.max_width > av.geometry.base_width ? av.geometry.max_width : av.geometry.base_width);
    int fboH = (int) (av.geometry.max_height > av.geometry.base_height ? av.geometry.max_height : av.geometry.base_height);
    /* From here until context_reset, the core's deinit would run its machine without a renderer, and crash. */
    if (!fbo_up(fboW, fboH)) {
        g.api.unload_game();
        close_core();
        return JNI_FALSE;
    }
    /* ParaLLEl-RDP: the core makes its Vulkan device on an instance from here. */
    if (g.vulkan && !n64vk_up(g.negotiation)) {
        LOGE("Vulkan could not start for ParaLLEl-RDP");
        g.api.unload_game();
        close_core();
        return JNI_FALSE;
    }
    /* The context is ready: the core sets up its renderer and starts the machine now (RetroArch does the same once
     * it has made the context, after load_game). */
    if (g.hw.context_reset) g.hw.context_reset();

    g.outRate = 48000.0;
    g.loaded = true;
    read_save_file();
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
#ifdef VDP_DESKTOP_GL
    take_soon();
#endif
    g.skipReadback = false;
    g.frameCounter++;
    if (++g.framesSinceFlush >= SAVE_FLUSH_FRAMES) {
        g.framesSinceFlush = 0;
        flush_save(false);
    }
}

/* Emu thread: the next runFrame isn't shown (a fast-forwarded frame), so its picture isn't read back. */
JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_skipNextReadback(JNIEnv* env, jobject thiz) {
    g.skipReadback = true;
}

/* Any thread: stick [stick] (0 the control stick, 1 the C buttons as a stick) at [x], [y] in -1..1, y down. */
JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_setAnalog(JNIEnv* env, jobject thiz, jint stick, jfloat x, jfloat y) {
    if (stick < 0 || stick > 1) return;
    float fx = x < -1.0f ? -1.0f : x > 1.0f ? 1.0f : x;
    float fy = y < -1.0f ? -1.0f : y > 1.0f ? 1.0f : y;
    atomic_store(&g_analog[stick][0], (int32_t) (fx * 32767.0f));
    atomic_store(&g_analog[stick][1], (int32_t) (fy * 32767.0f));
}

/* Sets core option [key] (a mupen64plus-* name); null [value] goes back to the core's default. Any thread. */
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
    if (g.vulkan || g.frameCounter == 0 || g.videoFrame >= g.frameCounter) return 0;
    uint64_t age = g.frameCounter - 1 - g.videoFrame;
    return (jint) (age > 8 ? 8 : age);
}

/* A number that changes with each new picture put into videoBuffer: the same number means the same picture. */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_pictureSerial(JNIEnv* env, jobject thiz) {
    return (jint) g.pictureSerial;
}

/* The camera the picture in videoBuffer was drawn with, into out (22 floats, see FrameCamera.h): a number that changes
 * with each new camera, or 0 when there is none (ParaLLEl-RDP, or a frame with no 3D in it). */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_frameCamera(JNIEnv* env, jobject thiz, jfloatArray out) {
    if (!g.loaded || g.vulkan || g.videoCameraSerial == 0 || (*env)->GetArrayLength(env, out) < CAMERA_VALUES) return 0;
    (*env)->SetFloatArrayRegion(env, out, 0, CAMERA_VALUES, g.videoCamera);
    return (jint) (g.videoCameraSerial & 0x7FFFFFFF);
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

JNIEXPORT jintArray JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_workerThreads(JNIEnv* env, jobject thiz) {
    return (*env)->NewIntArray(env, 0);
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

static bool write_file(const char* path, const void* data, size_t size) {
    FILE* file = fopen(path, "wb");
    if (!file) return false;
    bool ok = fwrite(data, 1, size, file) == size;
    return fclose(file) == 0 && ok;
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_reset(JNIEnv* env, jobject thiz) {
    if (g.loaded) g.api.reset();
}

/* Writes the save the game made just now, without waiting for the next look at it. For a paused game, whose save is about to be copied. */
JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_flushSave(JNIEnv* env, jobject thiz) {
    if (g.loaded) flush_save(false);
}

JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_saveState(JNIEnv* env, jobject thiz, jstring path) {
    size_t size = gbaduo_state_size();
    if (!size) return JNI_FALSE;
    void* buffer = malloc(size);
    if (!buffer) return JNI_FALSE;
    bool ok = gbaduo_state_save(buffer, size);
    if (ok) {
        const char* chars = (*env)->GetStringUTFChars(env, path, NULL);
        ok = chars && write_file(chars, buffer, size);
        if (chars) (*env)->ReleaseStringUTFChars(env, path, chars);
    }
    free(buffer);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_loadState(JNIEnv* env, jobject thiz, jstring path) {
    if (!g.loaded) return JNI_FALSE;
    const char* chars = (*env)->GetStringUTFChars(env, path, NULL);
    FILE* file = chars ? fopen(chars, "rb") : NULL;
    if (chars) (*env)->ReleaseStringUTFChars(env, path, chars);
    if (!file) return JNI_FALSE;
    bool ok = false;
    if (fseek(file, 0, SEEK_END) == 0) {
        long length = ftell(file);
        if (length > 0 && fseek(file, 0, SEEK_SET) == 0) {
            void* buffer = malloc((size_t) length);
            if (buffer && fread(buffer, 1, (size_t) length, file) == (size_t) length) {
                ok = gbaduo_state_load(buffer, (size_t) length);
            }
            free(buffer);
        }
    }
    fclose(file);
    return ok ? JNI_TRUE : JNI_FALSE;
}

/* The cartridge's game id, "CZLE" (what N64 pack manifests match on); "" when unknown. */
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

/* A copy of RDRAM (0x000000-0x7FFFFF, or the same at 0x80000000), in the N64's byte order, for the debug tools. */
JNIEXPORT jbyteArray JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_readRam(JNIEnv* env, jobject thiz, jlong address, jint length) {
    size_t size = 0;
    uint8_t* memory = ram(&size);
    if (!memory) {
        (*env)->ThrowNew(env, (*env)->FindClass(env, "java/lang/IllegalStateException"), "No N64 game loaded");
        return NULL;
    }
    jlong physical = address >= 0x80000000LL ? address - 0x80000000LL : address;
    bool valid = length > 0 && physical >= 0 && physical < (jlong) size && (jlong) length <= (jlong) size - physical;
    if (!valid) {
        (*env)->ThrowNew(env, (*env)->FindClass(env, "java/lang/IllegalArgumentException"), "Invalid N64 RAM range");
        return NULL;
    }
    jbyteArray result = (*env)->NewByteArray(env, length);
    if (!result) return NULL;
    jbyte* bytes = malloc((size_t) length);
    if (!bytes) return NULL;
    for (jint i = 0; i < length; i++) bytes[i] = (jbyte) memory[((size_t) physical + (size_t) i) ^ 3u];
    (*env)->SetByteArrayRegion(env, result, 0, length, bytes);
    free(bytes);
    return result;
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_unload(JNIEnv* env, jobject thiz) {
    if (!g.loaded) return;
    flush_save(false);
    glBindFramebuffer(GL_FRAMEBUFFER, g.gl.fbo);
    g.api.unload_game();
    if (g.hw.context_destroy) g.hw.context_destroy();
    g.api.deinit();
    n64vk_down();
    dlclose(g.api.handle);
    egl_down();
    reset_state();
}

/* Whether the N64 core library is there and speaks this libretro API. */
JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_selfTest(JNIEnv* env, jobject thiz) {
    if (g.loaded) return JNI_TRUE;
    struct LibretroApi api;
    if (!open_core(&api)) return JNI_FALSE;
    dlclose(api.handle);
    return JNI_TRUE;
}
