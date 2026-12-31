// The emulator core behind NativeCore: a small libretro frontend around the FCEUmm NES
// libretro core (engine/fceumm), which is built as its own shared library
// (libfceumm_libretro.so) and opened with dlopen, the way RetroArch loads cores.
//
// One game at a time, process-global. Every NativeCore call that touches the core runs
// on the emu thread, between frames.
//
// The picture is RGBA8888, 256x224: the NES's 256x240 with the 8 overscan lines at the top
// and bottom cropped, as FCEUmm and RetroArch do by default (a CRT hid them; many games leave
// garbage there). The audio is resampled from the core's rate to whatever AudioOut asks for.

#include <jni.h>
#include <dlfcn.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <android/log.h>

#include "libretro.h"

#include "bus.h"
#include "core_api.h"
#include "script.h"
#include "wide.h"

#define LOG_TAG "NESDuoCore"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

#define CORE_LIBRARY "libfceumm_libretro.so"

#define FRAME_W GBADUO_FRAME_W
#define FRAME_H GBADUO_FRAME_H
/* The largest picture the texture has room for: the uncropped 256x240 frame, with Wide view. */
/* Wide view (wide_ppu.c) can add this many columns. */
#define WIDE_MAX 128
#define VIDEO_MAX_W (FRAME_W + WIDE_MAX)
#define VIDEO_MAX_H 240

/* NES work RAM on the bus (see bus.h): 2 KB at 0x0000, mirrored up to 0x1FFF. */
#define WRAM_BASE 0x0000u
#define WRAM_SIZE 0x800u
#define WRAM_MIRROR_END 0x2000u
/* Battery-backed cartridge RAM at 0x6000-0x7FFF, where the CPU and RetroAchievements see it. */
#define SRAM_BASE 0x6000u
#define SRAM_MAX 0x2000u
/* The cartridge ROM (PRG then CHR, the iNES header left out), read-only, for packs that draw from it. */
#define ROM_BASE 0x1000000u

/* SRAM is compared with what's on disk this often and written when the game changed it. */
#define SAVE_FLUSH_FRAMES 60

#define AUDIO_IN_CAP 16384 /* stereo frames waiting to be resampled */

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
    /* Wide view: wide_ppu.c. */
    int (*wide_set)(int, uint32_t);
    int (*wide_left)(void);
    const uint16_t* (*wide_row)(int);
};

struct CoreState {
    bool loaded;
    struct LibretroApi api;
    enum retro_pixel_format pixelFormat;
    uint32_t* video;              /* videoW x videoH, rows packed, RGBA8888; room for VIDEO_MAX_W x VIDEO_MAX_H */
    unsigned videoW, videoH;      /* the last frame's size */
    unsigned wide;                /* the columns Wide view adds; 0 for off */
    bool wideShown;               /* the last frame had something in them */
    uint8_t* rom;                 /* the ROM as loaded (iNES header included), for hashing */
    size_t romSize;
    uint32_t crc32;               /* of the ROM without its iNES header (the No-Intro CRC) */
    char savePath[1024];
    char systemDir[1024];
    char contentPath[1100];       /* a name for the ROM: FCEUmm wants one even when handed the bytes */
    struct retro_game_info_ext gameInfo;
    uint8_t* sramShadow;          /* SRAM as last written to [savePath] */
    size_t sramSize;
    unsigned framesSinceFlush;
    uint64_t frameCounter;
    uint32_t keys;                /* GbaKeys bits for this frame */
    double sampleRate;            /* what the core produces */
    double fps;
    double outRate;               /* what AudioOut asked for */
};

static struct CoreState g;

static int16_t g_audioIn[AUDIO_IN_CAP * 2];
static int g_audioInFrames;
static double g_audioPos;

/* ---- ROM facts ---------------------------------------------------------------------------- */

static uint32_t crc32_of(const uint8_t* data, size_t size) {
    static uint32_t table[256];
    static bool ready;
    if (!ready) {
        for (uint32_t i = 0; i < 256; i++) {
            uint32_t c = i;
            for (int k = 0; k < 8; k++) c = (c & 1) ? 0xEDB88320u ^ (c >> 1) : c >> 1;
            table[i] = c;
        }
        ready = true;
    }
    uint32_t crc = 0xFFFFFFFFu;
    for (size_t i = 0; i < size; i++) crc = table[(crc ^ data[i]) & 0xFF] ^ (crc >> 8);
    return crc ^ 0xFFFFFFFFu;
}

/* An iNES / NES 2.0 file starts with a 16-byte header "NES\x1A" (plus a 512-byte trainer when flag 6 bit 2 says so). */
static size_t ines_header_size(const uint8_t* rom, size_t size) {
    if (size < 16 || memcmp(rom, "NES\x1a", 4) != 0) return 0;
    size_t header = 16;
    if ((rom[6] & 0x04) && size > 16 + 512) header += 512;
    return header;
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
    __android_log_print(priority, "fceumm", "%s", line);
}

static void apply_av_info(const struct retro_system_av_info* info) {
    if (info->timing.sample_rate > 1000.0) g.sampleRate = info->timing.sample_rate;
    if (info->timing.fps > 1.0) g.fps = info->timing.fps;
}

/* The core options this frontend sets; every other one keeps FCEUmm's default. */
static const char* option_value(const char* key) {
    static const struct { const char* key; const char* value; } OPTIONS[] = {
        {"fceumm_overscan_v_top", "8"},
        {"fceumm_overscan_v_bottom", "8"},
        {"fceumm_overscan_h_left", "0"},
        {"fceumm_overscan_h_right", "0"},
        {"fceumm_overscan", "disabled"},
        {"fceumm_sndrate", "48000"},
        {"fceumm_aspect", "8:7 PAR"},
        {"fceumm_nospritelimit", "disabled"},
        {"fceumm_turbo_enable", "Player 1"},
        {"fceumm_turbo_delay", "3"},
    };
    for (size_t i = 0; i < sizeof(OPTIONS) / sizeof(OPTIONS[0]); i++) {
        if (strcmp(OPTIONS[i].key, key) == 0) return OPTIONS[i].value;
    }
    return NULL;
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
    case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
    case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:
        *(const char**) data = g.systemDir[0] ? g.systemDir : NULL;
        return g.systemDir[0] != '\0';
    case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS:
        return true;
    case RETRO_ENVIRONMENT_GET_CAN_DUPE:
        *(bool*) data = true;
        return true;
    case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO:
        apply_av_info((const struct retro_system_av_info*) data);
        return true;
    case RETRO_ENVIRONMENT_SET_GEOMETRY:
    case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
    case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO:
    case RETRO_ENVIRONMENT_SET_SUBSYSTEM_INFO:
    case RETRO_ENVIRONMENT_SET_VARIABLES:
    case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_DISPLAY:
    case RETRO_ENVIRONMENT_SET_PERFORMANCE_LEVEL:
    case RETRO_ENVIRONMENT_SET_SUPPORT_ACHIEVEMENTS:
    case RETRO_ENVIRONMENT_SET_MEMORY_MAPS:
    case RETRO_ENVIRONMENT_SET_SERIALIZATION_QUIRKS:
        return true;
    case RETRO_ENVIRONMENT_GET_GAME_INFO_EXT:
        /* FCEUmm takes the ROM from here (it asks for a full path otherwise). */
        *(const struct retro_game_info_ext**) data = &g.gameInfo;
        return true;
    case RETRO_ENVIRONMENT_GET_VARIABLE: {
        struct retro_variable* var = (struct retro_variable*) data;
        const char* value = var && var->key ? option_value(var->key) : NULL;
        if (!value) return false;
        var->value = value;
        return true;
    }
    case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:
        *(bool*) data = false;
        return true;
    default:
        /* Core options stay at their defaults; everything else is unsupported. */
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

static void video_refresh(const void* data, unsigned width, unsigned height, size_t pitch) {
    if (!data || !g.video || width == 0 || height == 0) return; /* a duplicate frame: keep the last one */
    /* 256x224 normally (overscan cropped); anything larger is clipped to the texture. */
    unsigned cols = width < FRAME_W ? width : FRAME_W;
    unsigned outH = height < VIDEO_MAX_H ? height : VIDEO_MAX_H;
    unsigned outW = cols + g.wide, left = g.wide ? (unsigned) g.api.wide_left() : 0;
    const uint8_t* base = (const uint8_t*) data;
    g.wideShown = false;
    for (unsigned y = 0; y < outH; y++) {
        uint32_t* out = g.video + (size_t) y * outW;
        const uint8_t* line = base + (size_t) y * pitch;
        const uint8_t* beside = g.wide ? (const uint8_t*) g.api.wide_row((int) (y + (VIDEO_MAX_H - outH) / 2)) : NULL;
        for (unsigned x = 0; x < cols; x++) out[left + x] = pixel_at(line, x);
        for (unsigned x = 0; x < g.wide; x++) out[x < left ? x : cols + x] = beside ? pixel_at(beside, x) : 0xFF000000u;
        if (beside) g.wideShown = true;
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
 * GbaKeys bits for each RETRO_DEVICE_ID_JOYPAD_* id (B, Y, SELECT, START, UP, DOWN, LEFT, RIGHT, A, X).
 * The NES pad has A, B, Select and Start; FCEUmm reads its turbo buttons from the Y (turbo B)
 * and X (turbo A) ids, which the app's Y or L and X or R bits drive.
 */
static const uint32_t JOYPAD_BITS[12] = {
    GBADUO_KEY_B, GBADUO_KEY_Y | GBADUO_KEY_L, GBADUO_KEY_SELECT, GBADUO_KEY_START,
    GBADUO_KEY_UP, GBADUO_KEY_DOWN, GBADUO_KEY_LEFT, GBADUO_KEY_RIGHT,
    GBADUO_KEY_A, GBADUO_KEY_X | GBADUO_KEY_R, 0, 0,
};

static int16_t input_state(unsigned port, unsigned device, unsigned index, unsigned id) {
    (void) index;
    if (port != 0 || (device & RETRO_DEVICE_MASK) != RETRO_DEVICE_JOYPAD) return 0;
    if (id == RETRO_DEVICE_ID_JOYPAD_MASK) {
        int16_t mask = 0;
        for (unsigned i = 0; i < 12; i++) {
            if (g.keys & JOYPAD_BITS[i]) mask |= (int16_t) (1 << i);
        }
        return mask;
    }
    return id < 12 && (g.keys & JOYPAD_BITS[id]) ? 1 : 0;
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
    SYM(wide_set, "retro_vdp_wide_set");
    SYM(wide_left, "retro_vdp_wide_left");
    SYM(wide_row, "retro_vdp_wide_row");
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
    if (*size > SRAM_MAX) *size = SRAM_MAX;
    return *size ? data : NULL;
}

static uint8_t* wram(void) {
    if (!g.loaded) return NULL;
    if (g.api.get_memory_size(RETRO_MEMORY_SYSTEM_RAM) < WRAM_SIZE) return NULL;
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

/* Writes SRAM to the save file when it differs from what was written last (or [force]). */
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

/* ---- core_api.h: what rewind, cheats and achievements use ---------------------------------- */

bool gbaduo_core_loaded(void) {
    return g.loaded;
}

const void* gbaduo_rom(size_t* size) {
    if (size) *size = g.loaded ? g.romSize : 0;
    return g.loaded ? g.rom : NULL;
}

size_t gbaduo_state_size(void) {
    return g.loaded ? g.api.serialize_size() : 0;
}

bool gbaduo_state_save(void* buffer, size_t size) {
    return g.loaded && g.api.serialize(buffer, size);
}

bool gbaduo_state_load(const void* buffer, size_t size) {
    return g.loaded && g.api.unserialize(buffer, size);
}

void gbaduo_cheats_reset(void) {
    if (g.loaded) g.api.cheat_reset();
}

void gbaduo_cheat_set(unsigned index, bool enabled, const char* code) {
    if (g.loaded && code && code[0]) g.api.cheat_set(index, enabled, code);
}

/* ---- bus.h backend: script.c's mem.*, achievements and Studio go through these ------------- */

int gbaduo_bus_platform(void) {
    return g.loaded ? GBADUO_BUS_NES : GBADUO_BUS_NONE;
}

static uint8_t* bus_byte(uint32_t address) {
    if (!g.loaded) return NULL;
    if (address < WRAM_MIRROR_END) {
        uint8_t* ram = wram();
        return ram ? ram + (address & (WRAM_SIZE - 1)) : NULL;
    }
    if (address >= SRAM_BASE && address < SRAM_BASE + SRAM_MAX) {
        size_t size = 0;
        uint8_t* data = sram(&size);
        return data && address - SRAM_BASE < size ? data + (address - SRAM_BASE) : NULL;
    }
    if (address >= ROM_BASE && g.rom) {
        size_t skip = ines_header_size(g.rom, g.romSize);
        size_t offset = address - ROM_BASE;
        return offset < g.romSize - skip ? g.rom + skip + offset : NULL;
    }
    return NULL;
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

void gbaduo_bus_game_code(char out[9]) {
    memset(out, 0, 9);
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
    free(g.rom);
    free(g.sramShadow);
    memset(&g, 0, sizeof(g));
    g_audioInFrames = 0;
    g_audioPos = 0.0;
}

JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_load(JNIEnv* env, jobject thiz, jbyteArray rom, jstring savePath) {
    if (g.loaded) return JNI_FALSE;
    reset_state();

    jsize romSize = (*env)->GetArrayLength(env, rom);
    g.rom = romSize > 0 ? malloc((size_t) romSize) : NULL;
    g.video = calloc((size_t) VIDEO_MAX_W * VIDEO_MAX_H, sizeof(uint32_t));
    if (!g.rom || !g.video) {
        reset_state();
        return JNI_FALSE;
    }
    (*env)->GetByteArrayRegion(env, rom, 0, romSize, (jbyte*) g.rom);
    g.romSize = (size_t) romSize;
    size_t skip = ines_header_size(g.rom, g.romSize);
    g.crc32 = crc32_of(g.rom + skip, g.romSize - skip);
    for (size_t i = 0; i < (size_t) VIDEO_MAX_W * VIDEO_MAX_H; i++) g.video[i] = 0xFF000000u;
    g.videoW = FRAME_W;
    g.videoH = FRAME_H;

    const char* path = (*env)->GetStringUTFChars(env, savePath, NULL);
    snprintf(g.savePath, sizeof(g.savePath), "%s", path ? path : "");
    if (path) (*env)->ReleaseStringUTFChars(env, savePath, path);
    snprintf(g.systemDir, sizeof(g.systemDir), "%s", g.savePath);
    char* slash = strrchr(g.systemDir, '/');
    if (slash) *slash = '\0'; else g.systemDir[0] = '\0';

    if (!open_core(&g.api)) {
        reset_state();
        return JNI_FALSE;
    }
    g.pixelFormat = RETRO_PIXEL_FORMAT_0RGB1555;
    g.api.set_environment(environment);
    g.api.set_video_refresh(video_refresh);
    g.api.set_audio_sample(audio_sample);
    g.api.set_audio_sample_batch(audio_batch);
    g.api.set_input_poll(input_poll);
    g.api.set_input_state(input_state);
    g.api.init();

    snprintf(g.contentPath, sizeof(g.contentPath), "%s/game.nes", g.systemDir[0] ? g.systemDir : ".");
    g.gameInfo.full_path = g.contentPath;
    g.gameInfo.dir = g.systemDir[0] ? g.systemDir : ".";
    g.gameInfo.name = "game";
    g.gameInfo.ext = "nes";
    g.gameInfo.data = g.rom;
    g.gameInfo.size = g.romSize;
    g.gameInfo.file_in_archive = false;
    g.gameInfo.persistent_data = true;

    struct retro_game_info game = {
        .path = g.contentPath,
        .data = g.rom,
        .size = g.romSize,
        .meta = NULL,
    };
    if (!g.api.load_game(&game)) {
        LOGE("not a NES ROM the core can run");
        g.api.deinit();
        dlclose(g.api.handle);
        reset_state();
        return JNI_FALSE;
    }
    g.api.set_controller_port_device(0, RETRO_DEVICE_JOYPAD);

    struct retro_system_av_info av;
    memset(&av, 0, sizeof(av));
    g.api.get_system_av_info(&av);
    g.sampleRate = 48000.0;
    g.fps = 60.0988;
    apply_av_info(&av);
    g.outRate = 48000.0;
    g.loaded = true;
    read_save_file();
    LOGI("loaded: %zu bytes, crc32 %08X, %.4f fps, %.0f Hz", g.romSize, g.crc32, g.fps, g.sampleRate);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_runFrame(JNIEnv* env, jobject thiz, jint keys) {
    if (!g.loaded) return;
    g.keys = (uint32_t) keys;
    g.api.run();
    g.frameCounter++;
    if (++g.framesSinceFlush >= SAVE_FLUSH_FRAMES) {
        g.framesSinceFlush = 0;
        flush_save(false);
    }
}

/* The emulated machine's frames a second (60.0988 NTSC, 50.007 PAL); 0 without a game. */
JNIEXPORT jdouble JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_frameRate(JNIEnv* env, jobject thiz) {
    return g.loaded ? g.fps : 0.0;
}

/* The GBA layer probe has no NES counterpart: always off. */
JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_setLayerDepth(JNIEnv* env, jobject thiz, jboolean on) {
    return JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_layerWorld(JNIEnv* env, jobject thiz, jintArray out) {
    jint xy[2] = {0, 0};
    (*env)->SetIntArrayRegion(env, out, 0, 2, xy);
}

JNIEXPORT jobject JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_videoBuffer(JNIEnv* env, jobject thiz) {
    if (!g.video) return NULL;
    return (*env)->NewDirectByteBuffer(env, g.video, (jlong) VIDEO_MAX_W * VIDEO_MAX_H * 4);
}

/* The size of the frame now in videoBuffer: 256x224, wider with Wide view. */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_frameWidth(JNIEnv* env, jobject thiz) {
    return g.loaded ? (jint) g.videoW : 0;
}

JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_frameHeight(JNIEnv* env, jobject thiz) {
    return g.loaded ? (jint) g.videoH : 0;
}

/* Wide view, [width] columns across, for the games wide_ppu.c knows: the others stay as they are. */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_setWide(JNIEnv* env, jobject thiz, jint width, jint height) {
    if (!g.loaded) return 0;
    int columns = width - FRAME_W;
    g.wide = (unsigned) g.api.wide_set(columns < 0 ? 0 : columns > WIDE_MAX ? WIDE_MAX : columns, g.crc32);
    g.wideShown = false;
    return (jint) (FRAME_W + g.wide);
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_setWideProbe(JNIEnv* env, jobject thiz, jint width, jint height) {}

JNIEXPORT jfloat JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_wideCoverage(JNIEnv* env, jobject thiz) {
    return 0.0f;
}

JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_wideShown(JNIEnv* env, jobject thiz) {
    return g.loaded && g.wideShown;
}

JNIEXPORT jfloat JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_wideMatch(JNIEnv* env, jobject thiz) {
    return 0.0f;
}

JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_videoWidth(JNIEnv* env, jobject thiz) {
    return g.loaded ? (jint) (FRAME_W + g.wide) : 0;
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

JNIEXPORT jstring JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_gameCode(JNIEnv* env, jobject thiz) {
    char code[9];
    gbaduo_bus_game_code(code);
    return (*env)->NewStringUTF(env, code);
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

/* A copy of work RAM (0x0000-0x07FF on the bus) for the debug tools. */
JNIEXPORT jbyteArray JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_readRam(JNIEnv* env, jobject thiz, jlong address, jint length) {
    uint8_t* ram = wram();
    if (!ram) {
        (*env)->ThrowNew(env, (*env)->FindClass(env, "java/lang/IllegalStateException"), "No NES game loaded");
        return NULL;
    }
    bool valid = length > 0 && address >= WRAM_BASE && address < WRAM_BASE + WRAM_SIZE &&
        (jlong) length <= (jlong) (WRAM_BASE + WRAM_SIZE) - address;
    if (!valid) {
        (*env)->ThrowNew(env, (*env)->FindClass(env, "java/lang/IllegalArgumentException"), "Invalid NES RAM range");
        return NULL;
    }
    jbyteArray result = (*env)->NewByteArray(env, length);
    if (!result) return NULL;
    (*env)->SetByteArrayRegion(env, result, 0, length, (const jbyte*) (ram + (address - WRAM_BASE)));
    return result;
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_unload(JNIEnv* env, jobject thiz) {
    if (!g.loaded) return;
    flush_save(false);
    g.api.unload_game();
    g.api.deinit();
    dlclose(g.api.handle);
    reset_state();
}

/* Whether the NES core library is there and speaks this libretro API. */
JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_emu_NativeCore_selfTest(JNIEnv* env, jobject thiz) {
    if (g.loaded) return JNI_TRUE;
    struct LibretroApi api;
    if (!open_core(&api)) return JNI_FALSE;
    dlclose(api.handle);
    return JNI_TRUE;
}
