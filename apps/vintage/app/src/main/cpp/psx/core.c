// The emulator core behind NativeCore: a small libretro frontend around PCSX ReARMed
// (engine/pcsx_rearmed), which is built as its own shared library (libretro.so, by the
// :psxcore module) and opened with dlopen, the way RetroArch loads cores.
//
// A game can run on SwanStation instead (engine/swanstation with our changes, libswanstation.so
// from the :swancore module): slower, but it draws on the GPU at higher resolutions and loads HD
// textures. It draws through Vulkan (n64/vulkan.c), so its picture arrives one frame later. Both
// keep the same memory card; their save states are their own.
//
// One game at a time, process-global. Every NativeCore call that touches the core runs
// on the emu thread, between frames, except setOption, which any thread may call.
//
// A PlayStation disc is opened from a path (the core reads it as it plays): the app hands
// over the game's file as PlayerActivity's DiscMount laid it out (.cue with its tracks,
// .chd, .pbp, .m3u, ...). The BIOS comes from the system folder, where Settings > BIOS
// copies the player's own file; without one the core's built-in HLE BIOS runs.
//
// The picture is RGBA8888 at the size the core drew it: 256 to 640 wide and 224 to 480 tall
// natively, up to 1024x512 with the 2x enhanced resolution on. The app lays it out as a
// 320x240 game at 4:3 (FRAME_W x FRAME_H), like a TV showed every PlayStation mode; only the
// texture changes size. The audio is resampled from the core's rate to whatever AudioOut asks for.

#include <jni.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <android/log.h>

#include "libretro.h"

#include "bus.h"
#include "core_api.h"
#include "fdfile.h"
#include "script.h"
#include "wide.h"
#include "../n64/vulkan.h"

#define LOG_TAG "PS1DuoCore"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#define CORE_LIBRARY "libretro.so"
#define SWAN_LIBRARY "libswanstation.so"

#define FRAME_W GBADUO_FRAME_W
#define FRAME_H GBADUO_FRAME_H
/* The largest picture the core draws: VOUT_MAX_WIDTH x VOUT_MAX_HEIGHT in its libretro.c (2x enhanced). */
#define VIDEO_MAX_W 1024
#define VIDEO_MAX_H 512
/* SwanStation's: a 640x480 (PAL: 512) mode at the 4x the app offers. */
#define SWAN_VIDEO_MAX_W 2880
#define SWAN_VIDEO_MAX_H 2048

/* PlayStation main RAM (2 MB) on the bus (see bus.h): physical 0x000000, mirrored in KUSEG/KSEG0/KSEG1. */
#define RAM_SIZE 0x200000u
/* The memory card in slot 1 (128 KB), where RetroAchievements doesn't look: past the scratchpad. */
#define SRAM_MAX 0x80000u

/* The memory card is compared with what's on disk this often and written when the game changed it. */
#define SAVE_FLUSH_FRAMES 60

#define AUDIO_IN_CAP 16384 /* stereo frames waiting to be resampled */

#define MAX_OPTIONS 320 /* both cores', when a game of each ran */
#define MAX_DISCS 16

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
    /* Ours, in PCSX ReARMed only (psxcore/jni/texdump.c). */
    int (*texdump_start)(const char*);
    void (*texdump_stop)(void);
    int (*texdump_frame)(void);
    /* Ours, in SwanStation only (swancore/overlay). */
    void (*scene_motion_enable)(bool);
    unsigned (*scene_motion_serial)(void);
    const void* (*scene_motion)(int);
    void (*hd_textures_folder)(const char*);
    void (*widescreen_enable)(bool);
    bool (*widescreen_shown)(void);
};

/* How the scene moved up to one picture, for the frame smoothing (SceneMotion in swancore/overlay). */
#define MOTION_BYTES (160 * 120 * 4)
struct SceneMotion {
    unsigned serial;
    uint8_t cells[2][MOTION_BYTES];
};

struct CoreState {
    bool loaded;
    struct LibretroApi api;
    bool swan;                    /* SwanStation runs it, not PCSX ReARMed */
    bool vulkan;                  /* the core draws with Vulkan: its frames are fetched from the GPU */
    bool pictureThisRun;          /* the core showed a frame in this retro_run */
    struct retro_hw_render_callback hw;
    const struct retro_hw_render_context_negotiation_interface_vulkan* negotiation;
    char cacheDir[1024];          /* where SwanStation keeps its compiled shaders between games */
    enum retro_pixel_format pixelFormat;
    uint32_t* video;              /* videoW x videoH, rows packed, RGBA8888; room for videoMaxW x videoMaxH */
    unsigned videoMaxW, videoMaxH;
    unsigned videoW, videoH;      /* the last frame's size */
    uint32_t crc32;               /* the game's identity (see load) */
    char serial[16];              /* "SLUS-00892", or empty */
    char gamePath[1024];
    char savePath[1024];
    char systemDir[1024];
    char saveDir[1024];
    uint8_t* sramShadow;          /* the memory card as last written to [savePath] */
    size_t sramSize;
    unsigned framesSinceFlush;
    uint64_t frameCounter;
    uint32_t keys;                /* GbaKeys bits for this frame */
    double sampleRate;            /* what the core produces */
    double fps;
    double outRate;               /* what AudioOut asked for */
    struct retro_disk_control_ext_callback disk;
    bool hasDisk;
    retro_audio_buffer_status_callback_t audioStatus;
    double lastRunSeconds;        /* how long the last retro_run took, for auto frameskip */
    bool dumping;                 /* the texture dump is running */
    bool presented;               /* the last retro_run drew a new picture (not a duplicate) */
};

static struct CoreState g;

/* [0]: the picture in g.video's, [1]: the one's still on its way from the GPU. */
static struct SceneMotion g_motion[2];
static bool g_wantsMotion;

/* Whether 3D games may show more at the sides, for a 16:9 picture (WideScene in swancore/overlay), and whether each of the two
 * pictures is one: a 2D game, a movie or a painted room isn't. */
static bool g_wantsWide;
static bool g_wide[2];

static int16_t g_audioIn[AUDIO_IN_CAP * 2];
static int g_audioInFrames;
static double g_audioPos;

/* ---- core options -------------------------------------------------------------------------
 * The core lists its options (SET_VARIABLES, "Description; default|other|...") and reads them
 * with GET_VARIABLE. Each starts at the core's default; the app overrides any with setOption,
 * from any thread: the core notices at its next frame (GET_VARIABLE_UPDATE). */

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

/* SET_VARIABLES: each option's default is the first value after "; ". An overridden one keeps the app's value. */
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

/* GET_VARIABLE: the value string must outlive the call, so each option's own buffer is handed out. */
static bool get_option(struct retro_variable* var) {
    if (!var || !var->key) return false;
    pthread_mutex_lock(&g_optionsLock);
    struct Option* option = find_option(var->key);
    var->value = option && option->value[0] ? option->value : NULL;
    pthread_mutex_unlock(&g_optionsLock);
    return var->value != NULL;
}

/* ---- texture dump -------------------------------------------------------------------------
 * Asked for from any thread, started and stopped on the emu thread before the next frame. */

static pthread_mutex_t g_dumpLock = PTHREAD_MUTEX_INITIALIZER;
static char g_dumpBase[900];   /* the folder every game's own folder goes in; empty: off */
static bool g_dumpChanged;
static int g_dumpCount;        /* pictures saved this session; -1 when the folder can't be written */

/* ---- which emulator -----------------------------------------------------------------------
 * Chosen before a game loads; a running one keeps its own. */

static bool g_useSwan;
static char g_hdFolder[1024];  /* the HD textures of the game about to load; empty: none */
static char g_cacheDir[1024];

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
    __android_log_print(priority, g.swan ? "swanstation" : "pcsx_rearmed", "%s", line);
}

static void apply_av_info(const struct retro_system_av_info* info) {
    if (info->timing.sample_rate > 1000.0) g.sampleRate = info->timing.sample_rate;
    if (info->timing.fps > 1.0) g.fps = info->timing.fps;
}

static bool environment(unsigned cmd, void* data) {
    switch (cmd) {
    case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT: {
        enum retro_pixel_format format = *(const enum retro_pixel_format*) data;
        if (format != RETRO_PIXEL_FORMAT_RGB565 && format != RETRO_PIXEL_FORMAT_XRGB8888 &&
            format != RETRO_PIXEL_FORMAT_0RGB1555) {
            return false;
        }
        g.pixelFormat = format;
        return true;
    }
    case RETRO_ENVIRONMENT_GET_LOG_INTERFACE:
        ((struct retro_log_callback*) data)->log = core_log;
        return true;
    case RETRO_ENVIRONMENT_GET_VFS_INTERFACE: {
        /* The core reads the library's discs through the descriptors the app holds (fdfile.h), never by reopening them. */
        struct retro_vfs_interface_info* info = data;
        if (!info || info->required_interface_version > 3) return false;
        info->required_interface_version = 3;
        info->iface = (struct retro_vfs_interface*) gbaduo_vfs_interface();
        return true;
    }
    case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
        *(const char**) data = g.systemDir[0] ? g.systemDir : NULL;
        return g.systemDir[0] != '\0';
    case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
        *(const char**) data = g.saveDir[0] ? g.saveDir : NULL;
        return g.saveDir[0] != '\0';
    case RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY:
        *(const char**) data = g.cacheDir[0] ? g.cacheDir : NULL;
        return g.cacheDir[0] != '\0';
    case RETRO_ENVIRONMENT_SET_HW_RENDER: {
        const struct retro_hw_render_callback* hw = data;
        if (!g.swan || !hw || hw->context_type != RETRO_HW_CONTEXT_VULKAN) return false;
        g.hw = *hw;
        g.vulkan = true;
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
        if (!g.swan) return false;
        *(unsigned*) data = RETRO_HW_CONTEXT_VULKAN;
        return true;
    case RETRO_ENVIRONMENT_GET_JIT_CAPABLE:
        if (!g.swan) return false;
        *(bool*) data = true;
        return true;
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
    case RETRO_ENVIRONMENT_GET_DISK_CONTROL_INTERFACE_VERSION:
        *(unsigned*) data = 1;
        return true;
    case RETRO_ENVIRONMENT_SET_DISK_CONTROL_EXT_INTERFACE:
        if (data) {
            g.disk = *(const struct retro_disk_control_ext_callback*) data;
            g.hasDisk = g.disk.get_num_images && g.disk.set_image_index && g.disk.set_eject_state;
        }
        return true;
    case RETRO_ENVIRONMENT_SET_DISK_CONTROL_INTERFACE:
        if (data) {
            memset(&g.disk, 0, sizeof(g.disk));
            memcpy(&g.disk, data, sizeof(struct retro_disk_control_callback));
            g.hasDisk = g.disk.get_num_images && g.disk.set_image_index && g.disk.set_eject_state;
        }
        return true;
    case RETRO_ENVIRONMENT_SET_AUDIO_BUFFER_STATUS_CALLBACK:
        g.audioStatus = data ? ((const struct retro_audio_buffer_status_callback*) data)->callback : NULL;
        return true;
    case RETRO_ENVIRONMENT_SET_MINIMUM_AUDIO_LATENCY:
    case RETRO_ENVIRONMENT_SET_GEOMETRY:
    case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
    case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO:
    case RETRO_ENVIRONMENT_SET_SUBSYSTEM_INFO:
    case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_DISPLAY:
    case RETRO_ENVIRONMENT_SET_PERFORMANCE_LEVEL:
    case RETRO_ENVIRONMENT_SET_SUPPORT_ACHIEVEMENTS:
    case RETRO_ENVIRONMENT_SET_MEMORY_MAPS:
    case RETRO_ENVIRONMENT_SET_SERIALIZATION_QUIRKS:
        return true;
    default:
        /* Core options v1/v2 included: without them the core lists its options with SET_VARIABLES. */
        return false;
    }
}

static inline uint32_t rgba(uint32_t r8, uint32_t g8, uint32_t b8) {
    return 0xFF000000u | (b8 << 16) | (g8 << 8) | r8;
}

static inline uint32_t pixel_at(const uint8_t* row, unsigned x) {
    switch (g.pixelFormat) {
    case RETRO_PIXEL_FORMAT_XRGB8888: {
        uint32_t p = ((const uint32_t*) row)[x];
        return rgba((p >> 16) & 0xFF, (p >> 8) & 0xFF, p & 0xFF);
    }
    case RETRO_PIXEL_FORMAT_0RGB1555: {
        uint32_t p = ((const uint16_t*) row)[x];
        uint32_t r = (p >> 10) & 0x1F, gr = (p >> 5) & 0x1F, b = p & 0x1F;
        return rgba((r << 3) | (r >> 2), (gr << 3) | (gr >> 2), (b << 3) | (b >> 2));
    }
    default: {
        uint32_t p = ((const uint16_t*) row)[x];
        uint32_t r = (p >> 11) & 0x1F, gr = (p >> 5) & 0x3F, b = p & 0x1F;
        return rgba((r << 3) | (r >> 2), (gr << 2) | (gr >> 4), (b << 3) | (b >> 2));
    }
    }
}

/* The GPU's picture that was on its way, into [g.video]. */
static void take_picture(void) {
    unsigned w = 0, h = 0;
    if (g.video && n64vk_take(g.video, g.videoMaxW, g.videoMaxH, &w, &h)) {
        g.videoW = w;
        g.videoH = h;
        g.presented = true;
        g_wide[0] = g_wide[1];
        if (g_motion[0].serial != g_motion[1].serial) g_motion[0] = g_motion[1];
    }
}

/* The scene's motion for the picture the core just finished. */
static void keep_motion(void) {
    if (!g_wantsMotion || !g.api.scene_motion) return;
    unsigned serial = g.api.scene_motion_serial();
    if (serial == g_motion[1].serial) return;
    g_motion[1].serial = serial;
    for (int d = 0; d < 2; d++) {
        const void* cells = g.api.scene_motion(d);
        if (cells) memcpy(g_motion[1].cells[d], cells, MOTION_BYTES);
    }
}

static void video_refresh(const void* data, unsigned width, unsigned height, size_t pitch) {
    if (data == RETRO_HW_FRAME_BUFFER_VALID) {
        if (!g.vulkan || width == 0 || height == 0) return;
        /* The last picture's copy is done by now; this one's starts, and is taken next frame. */
        take_picture();
        n64vk_advance(n64vk_frame(width, height));
        keep_motion();
        g_wide[1] = g.api.widescreen_shown();
        g.pictureThisRun = true;
        return;
    }
    if (!data || !g.video || width == 0 || height == 0) return; /* a duplicate frame: keep the last one */
    g.presented = true;
    /* Kept as drawn; anything larger than the buffer (never, at the core's own limits) keeps its top-left part. */
    unsigned outW = width < g.videoMaxW ? width : g.videoMaxW;
    unsigned outH = height < g.videoMaxH ? height : g.videoMaxH;
    const uint8_t* base = (const uint8_t*) data;
    for (unsigned y = 0; y < outH; y++) {
        uint32_t* out = g.video + (size_t) y * outW;
        const uint8_t* line = base + (size_t) y * pitch;
        for (unsigned x = 0; x < outW; x++) out[x] = pixel_at(line, x);
    }
    g.videoW = outW;
    g.videoH = outH;
}

static size_t audio_batch(const int16_t* data, size_t frames) {
    if (frames > AUDIO_IN_CAP) {
        data += (frames - AUDIO_IN_CAP) * 2;
        frames = AUDIO_IN_CAP;
    }
    if (g_audioInFrames + (int) frames > AUDIO_IN_CAP) {
        /* Nobody is reading (paused speaker, fast-forward): drop the oldest. */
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
 * GbaKeys bit for each RETRO_DEVICE_ID_JOYPAD_* id (B, Y, SELECT, START, UP, DOWN, LEFT, RIGHT, A, X, L, R,
 * L2, R2, L3, R3). The core maps the RetroPad to the PlayStation pad: B Cross, A Circle, Y Square, X Triangle.
 */
#define JOYPAD_IDS 16
static const uint32_t JOYPAD_BITS[JOYPAD_IDS] = {
    GBADUO_KEY_B, GBADUO_KEY_Y, GBADUO_KEY_SELECT, GBADUO_KEY_START,
    GBADUO_KEY_UP, GBADUO_KEY_DOWN, GBADUO_KEY_LEFT, GBADUO_KEY_RIGHT,
    GBADUO_KEY_A, GBADUO_KEY_X, GBADUO_KEY_L, GBADUO_KEY_R,
    GBADUO_KEY_L2, GBADUO_KEY_R2, GBADUO_KEY_L3, GBADUO_KEY_R3,
};

static int16_t input_state(unsigned port, unsigned device, unsigned index, unsigned id) {
    (void) index;
    if (port != 0 || (device & RETRO_DEVICE_MASK) != RETRO_DEVICE_JOYPAD) return 0;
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

static bool open_core(struct LibretroApi* api, bool swan) {
    const char* library = swan ? SWAN_LIBRARY : CORE_LIBRARY;
    memset(api, 0, sizeof(*api));
    api->handle = dlopen(library, RTLD_NOW | RTLD_LOCAL);
    if (!api->handle) {
        LOGE("dlopen %s: %s", library, dlerror());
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
    if (swan) {
        SYM(hd_textures_folder, "retro_hd_textures_folder");
        SYM(scene_motion_enable, "retro_scene_motion_enable");
        SYM(scene_motion_serial, "retro_scene_motion_serial");
        SYM(scene_motion, "retro_scene_motion");
        SYM(widescreen_enable, "retro_widescreen_enable");
        SYM(widescreen_shown, "retro_widescreen_shown");
    } else {
        /* The PC's build has no dumper. */
        *(void**) (&api->texdump_start) = dlsym(api->handle, "retro_texdump_start");
        *(void**) (&api->texdump_stop) = dlsym(api->handle, "retro_texdump_stop");
        *(void**) (&api->texdump_frame) = dlsym(api->handle, "retro_texdump_frame");
    }
#undef SYM
    if (api->api_version() != RETRO_API_VERSION) {
        LOGE("libretro API %u, expected %u", api->api_version(), RETRO_API_VERSION);
        dlclose(api->handle);
        api->handle = NULL;
        return false;
    }
    return true;
}

/* The memory card in slot 1, which the core keeps as its save RAM. */
static void* sram(size_t* size) {
    if (!g.loaded) { *size = 0; return NULL; }
    void* data = g.api.get_memory_data(RETRO_MEMORY_SAVE_RAM);
    *size = data ? g.api.get_memory_size(RETRO_MEMORY_SAVE_RAM) : 0;
    if (*size > SRAM_MAX) *size = SRAM_MAX;
    return *size ? data : NULL;
}

static uint8_t* ram(void) {
    if (!g.loaded) return NULL;
    if (g.api.get_memory_size(RETRO_MEMORY_SYSTEM_RAM) < RAM_SIZE) return NULL;
    return (uint8_t*) g.api.get_memory_data(RETRO_MEMORY_SYSTEM_RAM);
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

/* Writes the memory card to the save file when it differs from what was written last (or [force]). */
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

static double now_seconds(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (double) ts.tv_sec + ts.tv_nsec / 1e9;
}

/*
 * The core's auto frameskip asks how full the speaker's buffer is. The emu thread paces frames by the
 * clock instead, so the answer is how much of a frame's time the last frame left over: a frame that took
 * longer than its share means the speaker is about to run dry.
 */
static void report_audio_status(void) {
    if (!g.audioStatus || g.fps <= 0.0) return;
    double budget = 1.0 / g.fps;
    double spare = (budget - g.lastRunSeconds) / budget;
    unsigned occupancy = spare <= 0.0 ? 0 : spare >= 1.0 ? 100 : (unsigned) (spare * 100.0);
    g.audioStatus(true, occupancy, g.lastRunSeconds > budget * 0.95);
}

/* ---- core_api.h: what rewind, cheats and achievements use ---------------------------------- */

bool gbaduo_core_loaded(void) {
    return g.loaded;
}

const void* gbaduo_rom(size_t* size) {
    if (size) *size = 0;
    return NULL;
}

const char* gbaduo_game_path(void) {
    return g.loaded ? g.gamePath : NULL;
}

size_t gbaduo_state_size(void) {
    return g.loaded ? g.api.serialize_size() : 0;
}

bool gbaduo_state_save(void* buffer, size_t size) {
    return g.loaded && g.api.serialize(buffer, size);
}

bool gbaduo_state_load(const void* buffer, size_t size) {
    if (!g.loaded || !g.api.unserialize(buffer, size)) return false;
    /* The picture still on its way from the GPU is from before the jump. */
    if (g.vulkan) n64vk_drop_pending();
    return true;
}

void gbaduo_cheats_reset(void) {
    if (g.loaded) g.api.cheat_reset();
}

void gbaduo_cheat_set(unsigned index, bool enabled, const char* code) {
    if (g.loaded && code && code[0]) g.api.cheat_set(index, enabled, code);
}

/* ---- bus.h backend: script.c's mem.*, achievements and Studio go through these ------------- */

int gbaduo_bus_platform(void) {
    return g.loaded ? GBADUO_BUS_PSX : GBADUO_BUS_NONE;
}

/*
 * Main RAM at its physical address 0x000000-0x1FFFFF (where RetroAchievements and most cheat lists put it)
 * and at the addresses the CPU uses for it: 0x80000000 (KSEG0), 0xA0000000 (KSEG1). The first 8 MB of each
 * mirror the 2 MB four times, as on the console.
 */
static uint8_t* bus_byte(uint32_t address) {
    if (!g.loaded) return NULL;
    uint32_t segment = address & 0xE0000000u;
    if (segment != 0 && segment != 0x80000000u && segment != 0xA0000000u) return NULL;
    uint32_t physical = address & 0x1FFFFFFFu;
    if (physical >= 0x800000u) return NULL;
    uint8_t* memory = ram();
    return memory ? memory + (physical & (RAM_SIZE - 1)) : NULL;
}

uint8_t gbaduo_bus_read8(uint32_t address) {
    uint8_t* p = bus_byte(address);
    return p ? *p : 0;
}

uint16_t gbaduo_bus_read16(uint32_t address) {
    return (uint16_t) (gbaduo_bus_read8(address) | (gbaduo_bus_read8(address + 1) << 8));
}

uint32_t gbaduo_bus_read32(uint32_t address) {
    return (uint32_t) gbaduo_bus_read16(address) | ((uint32_t) gbaduo_bus_read16(address + 2) << 16);
}

/* The disc's serial, "SLUS-00892"; empty when unknown. */
void gbaduo_bus_game_code(char out[GBADUO_GAME_CODE_SIZE]) {
    memset(out, 0, GBADUO_GAME_CODE_SIZE);
    if (g.loaded) snprintf(out, GBADUO_GAME_CODE_SIZE, "%s", g.serial);
}

uint32_t gbaduo_bus_crc32(void) {
    return g.loaded ? g.crc32 : 0;
}

/* Unchecked: only memwrite.c calls this, after its region check. */
void gbaduo_bus_write8(uint32_t address, uint8_t value) {
    uint8_t* p = bus_byte(address);
    if (p) *p = value;
}

/* ---- NativeCore ---------------------------------------------------------------------------- */

static void reset_state(void) {
    free(g.video);
    free(g.sramShadow);
    memset(&g, 0, sizeof(g));
    memset(g_motion, 0, sizeof(g_motion));
    g_wantsWide = false;
    memset(g_wide, 0, sizeof(g_wide));
    g_wantsMotion = false;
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

static void stop_core(void) {
    /* While the core still has its game: it lets go of what it made on the GPU. */
    if (n64vk_is_up() && g.hw.context_destroy) g.hw.context_destroy();
    g.api.unload_game();
    g.api.deinit();
    n64vk_down();
    dlclose(g.api.handle);
    memset(&g.api, 0, sizeof(g.api));
    memset(&g.hw, 0, sizeof(g.hw));
    g.negotiation = NULL;
    g.vulkan = false;
}

/* Opens the core and loads the game in it, up to the point where frames can run. */
static bool start_core(void) {
    if (!open_core(&g.api, g.swan)) return false;
    g.pixelFormat = RETRO_PIXEL_FORMAT_0RGB1555;
    g.api.set_environment(environment);
    g.api.set_video_refresh(video_refresh);
    g.api.set_audio_sample(audio_sample);
    g.api.set_audio_sample_batch(audio_batch);
    g.api.set_input_poll(input_poll);
    g.api.set_input_state(input_state);
    g.api.init();
    if (g.api.hd_textures_folder) g.api.hd_textures_folder(g_hdFolder);

    struct retro_game_info game = {
        .path = g.gamePath,
        .data = NULL,
        .size = 0,
        .meta = NULL,
    };
    if (!g.api.load_game(&game)) {
        g.api.deinit();
        dlclose(g.api.handle);
        memset(&g.api, 0, sizeof(g.api));
        g.vulkan = false;
        return false;
    }
    if (g.vulkan) {
        if (!n64vk_up(g.negotiation)) {
            LOGE("Vulkan could not start for SwanStation");
            stop_core();
            return false;
        }
        if (g.hw.context_reset) g.hw.context_reset();
    }
    return true;
}

static void set_option(const char* key, const char* value) {
    pthread_mutex_lock(&g_optionsLock);
    struct Option* option = add_option(key);
    if (option) {
        snprintf(option->value, sizeof(option->value), "%s", value);
        option->overridden = true;
        g_optionsChanged = true;
    }
    pthread_mutex_unlock(&g_optionsLock);
}

static bool start_core_without_gpu(void) {
    set_option("swanstation_GPU_Renderer", "Software");
    return start_core();
}

/*
 * Which emulator the next game runs on: SwanStation if [swan], with the HD textures in [hdFolder] (null for none)
 * and its compiled shaders kept in [cacheDir]; else PCSX ReARMed. Before loadDisc.
 */
JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_setPsxEmulator(JNIEnv* env, jobject thiz, jboolean swan, jstring hdFolder,
                                                 jstring cacheDir) {
    g_useSwan = swan == JNI_TRUE;
    copy_jstring(env, hdFolder, g_hdFolder, sizeof(g_hdFolder));
    copy_jstring(env, cacheDir, g_cacheDir, sizeof(g_cacheDir));
}

/* Whether the running game is on SwanStation. */
JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_psxOnSwanStation(JNIEnv* env, jobject thiz) {
    return g.loaded && g.swan ? JNI_TRUE : JNI_FALSE;
}

/* Whether the running game draws with the GPU: false when SwanStation had to do without Vulkan. */
JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_psxOnGpu(JNIEnv* env, jobject thiz) {
    return g.loaded && g.vulkan ? JNI_TRUE : JNI_FALSE;
}

/* Whether 3D games may show more at the sides, for a 16:9 picture; needs [psxOnGpu]. From the next frame. Emu thread. */
JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_setPsxWidescreen(JNIEnv* env, jobject thiz, jboolean on) {
    g_wantsWide = on == JNI_TRUE;
}

/* Whether the picture in videoBuffer is a 16:9 one. */
JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_psxPictureWide(JNIEnv* env, jobject thiz) {
    return g.loaded && g_wide[0] ? JNI_TRUE : JNI_FALSE;
}

/*
 * Starts the game at [gamePath] (a disc image the core opens itself), with its memory card at [savePath]
 * and the BIOS files in [systemDir]. [serial] ("SLUS-00892", or "") and [crc32] are the game's identity
 * as the app worked it out (see DiscInfo): packs and cheats match on them.
 */
JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_loadDisc(JNIEnv* env, jobject thiz, jstring gamePath, jstring savePath,
                                           jstring systemDir, jstring serial, jlong crc32) {
    if (g.loaded) return JNI_FALSE;
    reset_state();

    g.swan = g_useSwan;
    snprintf(g.cacheDir, sizeof(g.cacheDir), "%s", g_cacheDir);
    g.videoMaxW = g.swan ? SWAN_VIDEO_MAX_W : VIDEO_MAX_W;
    g.videoMaxH = g.swan ? SWAN_VIDEO_MAX_H : VIDEO_MAX_H;
    g.video = calloc((size_t) g.videoMaxW * g.videoMaxH, sizeof(uint32_t));
    if (!g.video) {
        reset_state();
        return JNI_FALSE;
    }
    for (size_t i = 0; i < (size_t) FRAME_W * FRAME_H; i++) g.video[i] = 0xFF000000u;
    g.videoW = FRAME_W;
    g.videoH = FRAME_H;

    copy_jstring(env, gamePath, g.gamePath, sizeof(g.gamePath));
    copy_jstring(env, savePath, g.savePath, sizeof(g.savePath));
    copy_jstring(env, systemDir, g.systemDir, sizeof(g.systemDir));
    copy_jstring(env, serial, g.serial, sizeof(g.serial));
    g.crc32 = (uint32_t) crc32;
    /* The game's own folder, for anything the core saves beside the memory card (a second card). */
    snprintf(g.saveDir, sizeof(g.saveDir), "%s", g.savePath);
    char* slash = strrchr(g.saveDir, '/');
    if (slash) *slash = '\0'; else g.saveDir[0] = '\0';
    if (!g.gamePath[0]) {
        reset_state();
        return JNI_FALSE;
    }

    /* SwanStation without Vulkan still plays, drawn by the CPU: no HD textures then, but the same states. */
    if (!start_core() && !(g.swan && start_core_without_gpu())) {
        LOGE("not a PlayStation disc the core can run: %s", g.gamePath);
        reset_state();
        return JNI_FALSE;
    }
    g.api.set_controller_port_device(0, RETRO_DEVICE_JOYPAD);

    struct retro_system_av_info av;
    memset(&av, 0, sizeof(av));
    g.api.get_system_av_info(&av);
    g.sampleRate = 44100.0;
    g.fps = 59.94;
    apply_av_info(&av);
    g.outRate = 48000.0;
    g.loaded = true;
    pthread_mutex_lock(&g_dumpLock);
    g_dumpChanged = g_dumpBase[0] != '\0';
    g_dumpCount = 0;
    pthread_mutex_unlock(&g_dumpLock);
    read_save_file();
    LOGI("loaded %s (%s, crc32 %08X), %.4f fps, %.0f Hz", g.gamePath, g.serial, g.crc32, g.fps, g.sampleRate);
    return JNI_TRUE;
}

static void set_dump_count(int count) {
    pthread_mutex_lock(&g_dumpLock);
    g_dumpCount = count;
    pthread_mutex_unlock(&g_dumpLock);
}

/* Starts or stops the texture dump when that was asked for since the last frame. */
static void apply_texture_dump(void) {
    char folder[1000] = "";
    pthread_mutex_lock(&g_dumpLock);
    bool changed = g_dumpChanged;
    g_dumpChanged = false;
    if (g_dumpBase[0] && g.serial[0]) snprintf(folder, sizeof(folder), "%s/%s", g_dumpBase, g.serial);
    else if (g_dumpBase[0]) snprintf(folder, sizeof(folder), "%s/game-%08X", g_dumpBase, g.crc32);
    pthread_mutex_unlock(&g_dumpLock);
    if (!changed || !g.api.texdump_start) return;
    g.dumping = false;
    g.api.texdump_stop();
    if (folder[0]) {
        g.dumping = g.api.texdump_start(folder) != 0;
        if (!g.dumping) LOGE("cannot dump textures to %s", folder);
    }
    set_dump_count(folder[0] && !g.dumping ? -1 : 0);
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_runFrame(JNIEnv* env, jobject thiz, jint keys) {
    if (!g.loaded) return;
    g.keys = (uint32_t) keys;
    report_audio_status();
    apply_texture_dump();
    g.presented = false;
    g.pictureThisRun = false;
    if (g.vulkan) {
        g.api.scene_motion_enable(g_wantsMotion);
        g.api.widescreen_enable(g_wantsWide);
    }
    double started = now_seconds();
    g.api.run();
    /* A frame with no new picture: the one on its way is ready by now. */
    if (g.vulkan && !g.pictureThisRun) take_picture();
    if (g.dumping) set_dump_count(g.api.texdump_frame());
    g.lastRunSeconds = now_seconds() - started;
    g.frameCounter++;
    if (++g.framesSinceFlush >= SAVE_FLUSH_FRAMES) {
        g.framesSinceFlush = 0;
        flush_save(false);
    }
}

/*
 * Sets core option [key] (a pcsx_rearmed_* or swanstation_* name) to [value]; null [value] goes back to the core's default
 * at the next game. Any thread, game loaded or not: a running game picks it up at its next frame.
 */
JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_setOption(JNIEnv* env, jobject thiz, jstring key, jstring value) {
    char k[64], v[64];
    copy_jstring(env, key, k, sizeof(k));
    copy_jstring(env, value, v, sizeof(v));
    if (!k[0]) return;
    if (value) {
        set_option(k, v);
        return;
    }
    pthread_mutex_lock(&g_optionsLock);
    struct Option* option = add_option(k);
    if (option) {
        option->overridden = false;
        g_optionsChanged = true;
    }
    pthread_mutex_unlock(&g_optionsLock);
}

/*
 * Saves the pictures the game draws with as PNG files under [folder], in a folder named after the game's serial;
 * null stops. Any thread, game loaded or not: it starts at the next frame.
 */
JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_setTextureDump(JNIEnv* env, jobject thiz, jstring folder) {
    char base[sizeof(g_dumpBase)];
    copy_jstring(env, folder, base, sizeof(base));
    pthread_mutex_lock(&g_dumpLock);
    if (strcmp(base, g_dumpBase) != 0) {
        memcpy(g_dumpBase, base, sizeof(base));
        g_dumpChanged = true;
    }
    pthread_mutex_unlock(&g_dumpLock);
}

/*
 * How the scene in videoBuffer's picture moved since the scene before it, into [out] (direct, 2 * 160 * 120 * 4 bytes, see
 * SceneMotion::GetMotion): returns the scene's number, one more for each scene that moved. 0 when it isn't known (PCSX
 * ReARMed, no Vulkan). Emu thread, between frames; it is kept from the first call on.
 */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_sceneMotion(JNIEnv* env, jobject thiz, jobject out) {
    if (!g.loaded || !g.vulkan || !g.api.scene_motion) return 0;
    g_wantsMotion = true;
    uint8_t* to = (*env)->GetDirectBufferAddress(env, out);
    if (!to || (*env)->GetDirectBufferCapacity(env, out) < (jlong) sizeof(g_motion[0].cells)) return 0;
    memcpy(to, g_motion[0].cells, sizeof(g_motion[0].cells));
    return (jint) (g_motion[0].serial & 0x7FFFFFFF);
}

/* How many pictures the dump has saved since the game started or it was turned on; -1 when it can't write them. */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_textureDumpCount(JNIEnv* env, jobject thiz) {
    pthread_mutex_lock(&g_dumpLock);
    int count = g_dumpCount;
    pthread_mutex_unlock(&g_dumpLock);
    return count;
}

/* The emulated machine's frames a second (59.94 NTSC, 50 PAL); 0 without a game. */
JNIEXPORT jdouble JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_frameRate(JNIEnv* env, jobject thiz) {
    return g.loaded ? g.fps : 0.0;
}

/* ---- discs ---------------------------------------------------------------------------------- */

/* How many discs the game has (an .m3u playlist or a multi-disc .pbp); 1 for a single disc, 0 without a game. */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_discCount(JNIEnv* env, jobject thiz) {
    if (!g.loaded) return 0;
    if (!g.hasDisk) return 1;
    unsigned n = g.disk.get_num_images();
    return n == 0 ? 1 : (jint) n;
}

/* Which disc is in (0-based). */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_discIndex(JNIEnv* env, jobject thiz) {
    if (!g.loaded || !g.hasDisk || !g.disk.get_image_index) return 0;
    return (jint) g.disk.get_image_index();
}

/* Disc [index]'s label as the core names it (its file name), or null. */
JNIEXPORT jstring JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_discLabel(JNIEnv* env, jobject thiz, jint index) {
    if (!g.loaded || !g.hasDisk || !g.disk.get_image_label || index < 0) return NULL;
    char label[512];
    label[0] = '\0';
    if (!g.disk.get_image_label((unsigned) index, label, sizeof(label)) || !label[0]) return NULL;
    return (*env)->NewStringUTF(env, label);
}

/*
 * Swaps to disc [index] the way a player would: opens the lid, changes the disc and closes it again,
 * so the game sees the lid open and reads the new disc. Emu thread, between frames.
 */
JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_setDisc(JNIEnv* env, jobject thiz, jint index) {
    if (!g.loaded || !g.hasDisk || index < 0) return JNI_FALSE;
    unsigned count = g.disk.get_num_images();
    if ((unsigned) index >= count) return JNI_FALSE;
    if (!g.disk.set_eject_state(true)) return JNI_FALSE;
    bool ok = g.disk.set_image_index((unsigned) index);
    g.disk.set_eject_state(false);
    LOGI("disc %d of %u in: %s", index + 1, count, ok ? "ok" : "failed");
    return ok ? JNI_TRUE : JNI_FALSE;
}

/* ---- picture and sound ---------------------------------------------------------------------- */

/* The GBA layer probe has no PlayStation counterpart: always off. */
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

JNIEXPORT jobject JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_videoBuffer(JNIEnv* env, jobject thiz) {
    if (!g.video) return NULL;
    return (*env)->NewDirectByteBuffer(env, g.video, (jlong) g.videoMaxW * g.videoMaxH * 4);
}

/* The size of the frame now in videoBuffer: 256 to 1024 wide, 224 to 512 tall (SwanStation: up to four times that). */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_frameWidth(JNIEnv* env, jobject thiz) {
    return g.loaded ? (jint) g.videoW : 0;
}

JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_frameHeight(JNIEnv* env, jobject thiz) {
    return g.loaded ? (jint) g.videoH : 0;
}

/* Wide view needs a GBA pack's world map: the PlayStation picture always stays its own size. */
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

/* Between frames: the rate AudioOut wants the samples at; see AudioOut. */
JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_setAudioRate(JNIEnv* env, jobject thiz, jdouble rate) {
    if (rate < 8000.0 || rate > 192000.0) return;
    g.outRate = rate;
}

#define AUDIO_MAX_FRAMES 4096
static short g_audioScratch[AUDIO_MAX_FRAMES * 2];

/* What the core produced since the last call, resampled (linearly) to the rate set with setAudioRate, interleaved. */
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

/* The disc's serial, "SLUS-00892" (what PlayStation pack manifests match on); "" when unknown. */
JNIEXPORT jstring JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_gameCode(JNIEnv* env, jobject thiz) {
    return (*env)->NewStringUTF(env, g.loaded ? g.serial : "");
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

/* A copy of main RAM (0x000000-0x1FFFFF, or the same at 0x80000000) for the debug tools. */
JNIEXPORT jbyteArray JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_readRam(JNIEnv* env, jobject thiz, jlong address, jint length) {
    uint8_t* memory = ram();
    if (!memory) {
        (*env)->ThrowNew(env, (*env)->FindClass(env, "java/lang/IllegalStateException"), "No PlayStation game loaded");
        return NULL;
    }
    jlong physical = address >= 0x80000000LL ? address - 0x80000000LL : address;
    bool valid = length > 0 && physical >= 0 && physical < RAM_SIZE && (jlong) length <= (jlong) RAM_SIZE - physical;
    if (!valid) {
        (*env)->ThrowNew(env, (*env)->FindClass(env, "java/lang/IllegalArgumentException"), "Invalid PlayStation RAM range");
        return NULL;
    }
    jbyteArray result = (*env)->NewByteArray(env, length);
    if (!result) return NULL;
    (*env)->SetByteArrayRegion(env, result, 0, length, (const jbyte*) (memory + physical));
    return result;
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_unload(JNIEnv* env, jobject thiz) {
    if (!g.loaded) return;
    flush_save(false);
    if (g.api.texdump_stop) g.api.texdump_stop();
    stop_core();
    reset_state();
}

/* Whether the PlayStation core library is there and speaks this libretro API. */
JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_selfTest(JNIEnv* env, jobject thiz) {
    if (g.loaded) return JNI_TRUE;
    struct LibretroApi api;
    if (!open_core(&api, false)) return JNI_FALSE;
    dlclose(api.handle);
    return JNI_TRUE;
}
