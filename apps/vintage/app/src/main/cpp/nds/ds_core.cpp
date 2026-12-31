// The emulator core behind NativeCore: a small frontend around melonDS (engine/melonDS, the Android
// port with an OpenGL ES 3.2 renderer), built into this library.
//
// One game at a time, process-global. Every NativeCore call that touches the core runs on the emu
// thread, between frames, except setOption and setTouch, which any thread may call.
//
// The DS has two 256x192 screens. Each has its own picture buffer here (videoBuffer(0) is the top
// screen, videoBuffer(1) the bottom one), so the app can put each screen wherever it likes. Both hold
// RGBA8888 at [frameWidth] x [frameHeight]: 256x192 with the software renderer, up to 8x that with
// the OpenGL one, whose frame is read back from the GPU (one frame behind, through two pixel-pack
// buffers, so the read never waits for the GPU).
//
// The OpenGL renderer runs in this thread's own EGL context (a small off-screen surface); the app's
// game views draw the read-back pictures in theirs. If an OpenGL ES 3.2 context can't be had, the
// software renderer runs instead.

#include <jni.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>
#include <sys/stat.h>
#include <android/log.h>
#include <dlfcn.h>
#include <errno.h>

#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl32.h>

#include <atomic>
#include <chrono>
#include <condition_variable>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include <zlib.h>

#include "NDS.h"
#include "NDSCart.h"
#include "GPU.h"
#include "GPU3D_Soft.h"
#include "GPU3D_OpenGL.h"
#include "SPI_Firmware.h"
#include "SPU.h"
#include "Savestate.h"
#include "Platform.h"
#include "Args.h"
#include "FreeBIOS.h"

extern "C" {
#include "bus.h"
#include "core_api.h"
#include "ds_rewind.h"
#include "script.h"
}

#define LOG_TAG "DSDuoCore"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

using namespace melonDS;

#define SCREEN_W 256
#define SCREEN_H 192
#define MAX_SCALE 8

/* DS main RAM: 4 MB at 0x02000000, mirrored up to 0x02FFFFFF. */
#define MAIN_RAM_BASE 0x02000000u
#define MAIN_RAM_SIZE 0x400000u
/* RetroAchievements' place for the ARM9's data TCM (16 KB), which has no fixed address on the console. */
#define DTCM_PSEUDO_BASE 0x0E000000u
#define DTCM_SIZE 0x4000u

/* The save memory is written to disk this many frames after the game last wrote it. */
#define SAVE_FLUSH_FRAMES 60

/* The DS runs at 33513982 Hz / (6 * 355 * 263) = 59.8261 frames a second. */
#define DS_FPS 59.8261

/* ---- settings (any thread sets them; the emu thread applies them between frames) ---------------- */

struct Settings {
    bool opengl = false;       // OpenGL ES renderer (upscaling) instead of the software one
    int scale = 1;             // OpenGL internal resolution, 1-8
    bool betterPolygons = false;
    bool threaded = true;      // software renderer on its own thread
    bool jit = true;           // the ARM JIT (from the next game)
    bool interpolation = false; // audio: cosine interpolation
};

static std::mutex g_settingsLock;
static Settings g_settings;
static bool g_settingsChanged = false;

/* ---- the game ------------------------------------------------------------------------------- */

struct Core {
    bool loaded = false;
    std::unique_ptr<NDS> nds;
    uint32_t crc32 = 0;
    char gameCode[8] = {0};
    std::string romPath, savePath, systemDir, romName;

    // pictures: one buffer per screen, room for MAX_SCALE
    uint32_t* screens[2] = {nullptr, nullptr};
    int frameW = SCREEN_W, frameH = SCREEN_H;
    uint64_t frameCounter = 0;
    uint32_t keys = 0;
    int touchX = 0, touchY = 0;   // the stylus the last frame ran with (rewind records it)
    bool touchDown = false;

    // save memory
    std::mutex saveLock;
    std::vector<uint8_t> saveData;
    bool saveDirty = false;
    unsigned framesSinceSaveWrite = 0;

    // renderer as running now
    bool glActive = false;
    int glScale = 1;
    bool threadedActive = false;

    double outRate = 48000.0;  // the rate melonDS's output was set up at; small steering is a skew on it

    // state scratch for rewind and state files
    std::unique_ptr<Savestate> scratch;
    std::vector<uint8_t> scratchBuffer;
};

static Core g;

static std::atomic<int> g_touchX{0}, g_touchY{0};
static std::atomic<bool> g_touchDown{false};
static std::atomic<bool> g_lidClosed{false};

/* ---- EGL / OpenGL ------------------------------------------------------------------------------ */

struct Gl {
    EGLDisplay display = EGL_NO_DISPLAY;
    EGLContext context = EGL_NO_CONTEXT;
    EGLSurface surface = EGL_NO_SURFACE;
    GLuint program = 0;
    GLint scaleLoc = -1;
    GLuint vao = 0;
    GLuint fbo = 0, fboTex = 0;
    int fboW = 0, fboH = 0;
    // Frames are read back through a ring of buffers, each with a fence, and only a read the GPU has finished is
    // copied out: when the GPU runs behind (big 3D scenes at a high resolution) the emu thread shows the last finished
    // picture instead of waiting for the GPU, which made frames late.
    static constexpr int PBOS = 3;
    GLuint pbo[PBOS] = {0, 0, 0};
    GLsync fence[PBOS] = {nullptr, nullptr, nullptr}; // a read waiting to be copied out
    int pboFilled[PBOS] = {0, 0, 0}; // scale the buffer was read at; 0: nothing in it
    int pboNext = 0;
};


static Gl gl;

// How long a frame waits for the GPU to finish the oldest read before giving up on it (see gl_read_frame).
static constexpr GLuint64 READBACK_WAIT_NS = 100ull * 1000 * 1000;

// Set by skipNextReadback: the next frame isn't shown (fast-forward shows only the last frame of each batch), so
// its picture isn't read back from the GPU. One frame only; every other frame reads back.
static std::atomic<bool> g_skipReadback{false};

static void gl_drop_reads(void) {
    for (int i = 0; i < Gl::PBOS; i++) {
        if (gl.fence[i]) glDeleteSync(gl.fence[i]);
        gl.fence[i] = nullptr;
        gl.pboFilled[i] = 0;
    }
}

static bool egl_up(void) {
    gl.display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (gl.display == EGL_NO_DISPLAY || !eglInitialize(gl.display, nullptr, nullptr)) {
        LOGE("no EGL display");
        gl.display = EGL_NO_DISPLAY;
        return false;
    }
    const EGLint configAttribs[] = {
        EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
        EGL_DEPTH_SIZE, 24, EGL_STENCIL_SIZE, 8,
        EGL_NONE,
    };
    EGLConfig config;
    EGLint count = 0;
    if (!eglChooseConfig(gl.display, configAttribs, &config, 1, &count) || count < 1) {
        LOGE("no EGL config for OpenGL ES 3");
        return false;
    }
    eglBindAPI(EGL_OPENGL_ES_API);
    const EGLint contextAttribs[] = {EGL_CONTEXT_MAJOR_VERSION, 3, EGL_CONTEXT_MINOR_VERSION, 2, EGL_NONE};
    gl.context = eglCreateContext(gl.display, config, EGL_NO_CONTEXT, contextAttribs);
    if (gl.context == EGL_NO_CONTEXT) {
        LOGE("no OpenGL ES 3.2 context (0x%x)", eglGetError());
        return false;
    }
    const EGLint surfaceAttribs[] = {EGL_WIDTH, 16, EGL_HEIGHT, 16, EGL_NONE};
    gl.surface = eglCreatePbufferSurface(gl.display, config, surfaceAttribs);
    if (gl.surface == EGL_NO_SURFACE || !eglMakeCurrent(gl.display, gl.surface, gl.surface, gl.context)) {
        LOGE("cannot make the EGL context current (0x%x)", eglGetError());
        return false;
    }
    LOGI("OpenGL ES: %s / %s", (const char*) glGetString(GL_VERSION), (const char*) glGetString(GL_RENDERER));
    return true;
}

static void gl_free_readback(void) {
    if (gl.fbo) glDeleteFramebuffers(1, &gl.fbo);
    if (gl.fboTex) glDeleteTextures(1, &gl.fboTex);
    gl_drop_reads();
    if (gl.pbo[0]) glDeleteBuffers(Gl::PBOS, gl.pbo);
    gl.fbo = gl.fboTex = 0;
    for (GLuint& b : gl.pbo) b = 0;
    gl.fboW = gl.fboH = 0;
}

static void egl_down(void) {
    if (gl.display == EGL_NO_DISPLAY) return;
    if (gl.context != EGL_NO_CONTEXT) {
        gl_free_readback();
        if (gl.program) glDeleteProgram(gl.program);
        if (gl.vao) glDeleteVertexArrays(1, &gl.vao);
    }
    gl.program = 0;
    gl.vao = 0;
    eglMakeCurrent(gl.display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    if (gl.surface != EGL_NO_SURFACE) eglDestroySurface(gl.display, gl.surface);
    if (gl.context != EGL_NO_CONTEXT) eglDestroyContext(gl.display, gl.context);
    eglTerminate(gl.display);
    gl.display = EGL_NO_DISPLAY;
    gl.context = EGL_NO_CONTEXT;
    gl.surface = EGL_NO_SURFACE;
}

/*
 * The readback pass: the compositor's output (both screens stacked, a 2-line gap between them, in BGR
 * order) drawn into a texture of exactly the two screens, in RGBA, row 0 the top screen's first line.
 */
static const char* kReadbackVS = R"(#version 300 es
void main() {
    vec2 p = vec2(float((gl_VertexID & 1) * 4 - 1), float((gl_VertexID & 2) * 2 - 1));
    gl_Position = vec4(p, 0.0, 1.0);
}
)";

static const char* kReadbackFS = R"(#version 300 es
precision highp float;
uniform sampler2D source;
uniform int scale;
out vec4 color;
void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    int screenH = 192 * scale;
    if (p.y >= screenH) p.y += 2 * scale; // skip the gap between the screens
    vec4 c = texelFetch(source, p, 0);
    color = vec4(c.b, c.g, c.r, 1.0);
}
)";

static GLuint compile(GLenum type, const char* source) {
    GLuint shader = glCreateShader(type);
    glShaderSource(shader, 1, &source, nullptr);
    glCompileShader(shader);
    GLint ok = 0;
    glGetShaderiv(shader, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char log[512];
        glGetShaderInfoLog(shader, sizeof(log), nullptr, log);
        LOGE("readback shader: %s", log);
        glDeleteShader(shader);
        return 0;
    }
    return shader;
}

static bool gl_readback_program(void) {
    if (gl.program) return true;
    GLuint vs = compile(GL_VERTEX_SHADER, kReadbackVS);
    GLuint fs = compile(GL_FRAGMENT_SHADER, kReadbackFS);
    if (!vs || !fs) return false;
    gl.program = glCreateProgram();
    glAttachShader(gl.program, vs);
    glAttachShader(gl.program, fs);
    glLinkProgram(gl.program);
    glDeleteShader(vs);
    glDeleteShader(fs);
    GLint ok = 0;
    glGetProgramiv(gl.program, GL_LINK_STATUS, &ok);
    if (!ok) {
        glDeleteProgram(gl.program);
        gl.program = 0;
        return false;
    }
    gl.scaleLoc = glGetUniformLocation(gl.program, "scale");
    glUseProgram(gl.program);
    glUniform1i(glGetUniformLocation(gl.program, "source"), 0);
    glGenVertexArrays(1, &gl.vao);
    return true;
}

static void gl_size_readback(int scale) {
    int w = SCREEN_W * scale, h = SCREEN_H * 2 * scale;
    if (gl.fbo && gl.fboW == w && gl.fboH == h) return;
    gl_free_readback();
    glGenTextures(1, &gl.fboTex);
    glBindTexture(GL_TEXTURE_2D, gl.fboTex);
    glTexStorage2D(GL_TEXTURE_2D, 1, GL_RGBA8, w, h);
    glGenFramebuffers(1, &gl.fbo);
    glBindFramebuffer(GL_FRAMEBUFFER, gl.fbo);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, gl.fboTex, 0);
    glGenBuffers(Gl::PBOS, gl.pbo);
    for (int i = 0; i < Gl::PBOS; i++) {
        glBindBuffer(GL_PIXEL_PACK_BUFFER, gl.pbo[i]);
        glBufferData(GL_PIXEL_PACK_BUFFER, (GLsizeiptr) w * h * 4, nullptr, GL_STREAM_READ);
    }
    glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
    gl.fboW = w;
    gl.fboH = h;
}

/* Copies a finished read out of [slot] into the screens' pictures. */
static void gl_copy_out(int slot) {
    glBindBuffer(GL_PIXEL_PACK_BUFFER, gl.pbo[slot]);
    size_t bytes = (size_t) gl.fboW * gl.fboH * 4;
    const void* data = glMapBufferRange(GL_PIXEL_PACK_BUFFER, 0, (GLsizeiptr) bytes, GL_MAP_READ_BIT);
    if (data) {
        size_t half = bytes / 2;
        memcpy(g.screens[0], data, half);
        memcpy(g.screens[1], (const uint8_t*) data + half, half);
        glUnmapBuffer(GL_PIXEL_PACK_BUFFER);
        g.frameW = SCREEN_W * gl.pboFilled[slot];
        g.frameH = SCREEN_H * gl.pboFilled[slot];
    }
}

/* After a frame with the OpenGL renderer: reads this frame back and hands over the last one's. */
static void gl_read_frame(void) {
    Renderer3D& renderer = g.nds->GPU.GetRenderer3D();
    if (!renderer.Accelerated || !gl_readback_program()) return;
    int scale = g.glScale;
    gl_size_readback(scale);

    glBindFramebuffer(GL_FRAMEBUFFER, gl.fbo);
    glViewport(0, 0, gl.fboW, gl.fboH);
    glDisable(GL_DEPTH_TEST);
    glDisable(GL_STENCIL_TEST);
    glDisable(GL_BLEND);
    glDisable(GL_SCISSOR_TEST);
    glColorMask(GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE);
    glUseProgram(gl.program);
    glUniform1i(gl.scaleLoc, scale);
    glActiveTexture(GL_TEXTURE0);
    renderer.BindOutputTexture(g.nds->GPU.FrontBuffer);
    glBindVertexArray(gl.vao);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);

    int slot = gl.pboNext;
    if (gl.fence[slot]) {
        // The oldest read, still not finished: the GPU is a whole ring of frames behind (fast-forward runs frames
        // back to back). Dropping it here, as this used to, threw away every read before the GPU got to it, so the
        // picture froze while the game ran on. Wait for it instead and show it: the GPU sets the pace.
        GLenum st = glClientWaitSync(gl.fence[slot], GL_SYNC_FLUSH_COMMANDS_BIT, READBACK_WAIT_NS);
        if ((st == GL_ALREADY_SIGNALED || st == GL_CONDITION_SATISFIED) && gl.pboFilled[slot] == scale) gl_copy_out(slot);
        glDeleteSync(gl.fence[slot]);
        gl.fence[slot] = nullptr;
        glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
        glBindFramebuffer(GL_FRAMEBUFFER, gl.fbo);
    }
    glBindBuffer(GL_PIXEL_PACK_BUFFER, gl.pbo[slot]);
    glPixelStorei(GL_PACK_ALIGNMENT, 4);
    glReadPixels(0, 0, gl.fboW, gl.fboH, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
    gl.fence[slot] = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
    gl.pboFilled[slot] = scale;
    gl.pboNext = (slot + 1) % Gl::PBOS;
    glFlush(); // start the GPU on this frame now, so its read is done by the time it is wanted

    // The newest earlier read that the GPU has finished, without waiting; older ones are dropped.
    for (int back = 1; back < Gl::PBOS; back++) {
        int ready = (slot + Gl::PBOS - back) % Gl::PBOS;
        if (!gl.fence[ready] || gl.pboFilled[ready] != scale) continue;
        GLenum st = glClientWaitSync(gl.fence[ready], 0, 0);
        if (st != GL_ALREADY_SIGNALED && st != GL_CONDITION_SATISFIED) continue;
        gl_copy_out(ready);
        for (int older = back; older < Gl::PBOS; older++) {
            int o = (slot + Gl::PBOS - older) % Gl::PBOS;
            if (gl.fence[o]) glDeleteSync(gl.fence[o]);
            gl.fence[o] = nullptr;
        }
        break;
    }
    glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
}

/* After a frame with the software renderer: the two 256x192 pictures, 0xAARRGGBB, into RGBA bytes. */
static void soft_read_frame(void) {
    int front = g.nds->GPU.FrontBuffer;
    for (int s = 0; s < 2; s++) {
        const u32* src = g.nds->GPU.Framebuffer[front][s].get();
        if (!src) return;
        uint32_t* dst = g.screens[s];
        for (int i = 0; i < SCREEN_W * SCREEN_H; i++) {
            uint32_t p = src[i];
            dst[i] = 0xFF000000u | ((p & 0xFF) << 16) | (p & 0xFF00) | ((p >> 16) & 0xFF);
        }
    }
    g.frameW = SCREEN_W;
    g.frameH = SCREEN_H;
}

/* Puts in the renderer the settings ask for; OpenGL only when this thread has a context. */
static void apply_renderer(const Settings& s) {
    if (!g.nds) return;
    bool wantGl = s.opengl;
    if (wantGl && gl.context == EGL_NO_CONTEXT && !egl_up()) {
        egl_down();
        wantGl = false;
    }
    if (wantGl) {
        if (!g.glActive) {
            auto renderer = GLRenderer::New();
            if (!renderer) {
                LOGE("OpenGL renderer unavailable: software instead");
                wantGl = false;
            } else {
                renderer->SetRenderSettings(s.betterPolygons, s.scale);
                g.nds->GPU.SetRenderer3D(std::move(renderer));
                // Shaders compile before the first frame, so play doesn't stutter while they do.
                int current = 0, count = 1;
                Renderer3D& r = g.nds->GPU.GetRenderer3D();
                while (r.NeedsShaderCompile()) r.ShaderCompileStep(current, count);
                g.glActive = true;
                g.threadedActive = false;
                gl_drop_reads();
            }
        } else {
            static_cast<GLRenderer&>(g.nds->GPU.GetRenderer3D()).SetRenderSettings(s.betterPolygons, s.scale);
        }
        if (wantGl) g.glScale = s.scale;
    }
    if (!wantGl) {
        if (g.glActive || g.nds->GPU.GetRenderer3D().Accelerated) {
            g.nds->GPU.SetRenderer3D(std::make_unique<SoftRenderer>());
            g.glActive = false;
            g.threadedActive = false;
        }
        if (s.threaded != g.threadedActive) {
            static_cast<SoftRenderer&>(g.nds->GPU.GetRenderer3D()).SetThreaded(s.threaded, g.nds->GPU);
            g.threadedActive = s.threaded;
        }
        g.glScale = 1;
    }
    g.nds->SPU.SetInterpolation(s.interpolation ? AudioInterpolation::Cosine : AudioInterpolation::None);
}

static void apply_settings_if_changed(void) {
    Settings s;
    {
        std::lock_guard<std::mutex> lock(g_settingsLock);
        if (!g_settingsChanged) return;
        g_settingsChanged = false;
        s = g_settings;
    }
    apply_renderer(s);
}

/* ---- save memory -------------------------------------------------------------------------------- */

static bool write_file(const char* path, const void* data, size_t size) {
    std::string partial = std::string(path) + ".part";
    FILE* file = fopen(partial.c_str(), "wb");
    if (!file) return false;
    bool ok = fwrite(data, 1, size, file) == size;
    ok = fclose(file) == 0 && ok;
    if (ok && rename(partial.c_str(), path) == 0) return true;
    remove(partial.c_str());
    return false;
}

static void flush_save(bool force) {
    std::vector<uint8_t> copy;
    {
        std::lock_guard<std::mutex> lock(g.saveLock);
        if (!g.saveDirty && !force) return;
        if (g.saveData.empty()) return;
        copy = g.saveData;
        g.saveDirty = false;
    }
    if (!write_file(g.savePath.c_str(), copy.data(), copy.size())) LOGE("save file not written");
}

/* ---- melonDS's platform layer ------------------------------------------------------------------- */

namespace melonDS::Platform {

void SignalStop(StopReason reason, void* userdata) {
    LOGI("the DS stopped (%d)", (int) reason);
}

static const char* mode_string(FileMode mode) {
    if (mode & FileMode::Append) return mode & FileMode::Read ? "a+b" : "ab";
    if ((mode & FileMode::ReadWrite) == FileMode::ReadWrite) {
        return (mode & FileMode::Preserve) ? "r+b" : "w+b";
    }
    if (mode & FileMode::Write) return (mode & FileMode::Preserve) ? "r+b" : "wb";
    return "rb";
}

std::string GetLocalFilePath(const std::string& filename) {
    if (filename.empty() || filename[0] == '/') return filename;
    return g.systemDir + "/" + filename;
}

FileHandle* OpenFile(const std::string& path, FileMode mode) {
    if ((mode & FileMode::ReadWrite) == FileMode::None) return nullptr;
    if ((mode & FileMode::NoCreate) && access(path.c_str(), F_OK) != 0) return nullptr;
    const char* m = mode_string(mode);
    FILE* file = fopen(path.c_str(), m);
    if (!file && (mode & FileMode::Preserve) && (mode & FileMode::Write) && !(mode & FileMode::NoCreate)) {
        file = fopen(path.c_str(), "w+b");
    }
    return reinterpret_cast<FileHandle*>(file);
}

FileHandle* OpenLocalFile(const std::string& path, FileMode mode) {
    return OpenFile(GetLocalFilePath(path), mode);
}

bool FileExists(const std::string& name) { return access(name.c_str(), F_OK) == 0; }
bool LocalFileExists(const std::string& name) { return FileExists(GetLocalFilePath(name)); }

bool CheckFileWritable(const std::string& filepath) {
    FILE* file = fopen(filepath.c_str(), "ab");
    if (!file) return false;
    fclose(file);
    return true;
}

bool CheckLocalFileWritable(const std::string& filepath) { return CheckFileWritable(GetLocalFilePath(filepath)); }

bool CloseFile(FileHandle* file) { return fclose(reinterpret_cast<FILE*>(file)) == 0; }
bool IsEndOfFile(FileHandle* file) { return feof(reinterpret_cast<FILE*>(file)) != 0; }
bool FileReadLine(char* str, int count, FileHandle* file) { return fgets(str, count, reinterpret_cast<FILE*>(file)) != nullptr; }
u64 FilePosition(FileHandle* file) { return (u64) ftello(reinterpret_cast<FILE*>(file)); }

bool FileSeek(FileHandle* file, s64 offset, FileSeekOrigin origin) {
    int whence = origin == FileSeekOrigin::Start ? SEEK_SET : origin == FileSeekOrigin::Current ? SEEK_CUR : SEEK_END;
    return fseeko(reinterpret_cast<FILE*>(file), offset, whence) == 0;
}

void FileRewind(FileHandle* file) { rewind(reinterpret_cast<FILE*>(file)); }
u64 FileRead(void* data, u64 size, u64 count, FileHandle* file) { return fread(data, size, count, reinterpret_cast<FILE*>(file)); }
bool FileFlush(FileHandle* file) { return fflush(reinterpret_cast<FILE*>(file)) == 0; }
u64 FileWrite(const void* data, u64 size, u64 count, FileHandle* file) { return fwrite(data, size, count, reinterpret_cast<FILE*>(file)); }

u64 FileWriteFormatted(FileHandle* file, const char* fmt, ...) {
    va_list args;
    va_start(args, fmt);
    int n = vfprintf(reinterpret_cast<FILE*>(file), fmt, args);
    va_end(args);
    return n < 0 ? 0 : (u64) n;
}

u64 FileLength(FileHandle* file) {
    FILE* f = reinterpret_cast<FILE*>(file);
    off_t pos = ftello(f);
    fseeko(f, 0, SEEK_END);
    off_t length = ftello(f);
    fseeko(f, pos, SEEK_SET);
    return (u64) length;
}

void Log(LogLevel level, const char* fmt, ...) {
    char line[512];
    va_list args;
    va_start(args, fmt);
    vsnprintf(line, sizeof(line), fmt, args);
    va_end(args);
    int priority = level == LogLevel::Error ? ANDROID_LOG_ERROR : level == LogLevel::Warn ? ANDROID_LOG_WARN
        : level == LogLevel::Info ? ANDROID_LOG_INFO : ANDROID_LOG_DEBUG;
    __android_log_print(priority, "melonDS", "%s", line);
}

struct Thread {
    std::thread thread;
};

/*
 * The threads melonDS runs beside the emu thread (the software renderer's): their ids, so the emu thread can put them
 * in its performance hint session with itself (see FrameHint). Each inherits the emu thread's priority.
 */
static std::mutex g_workersLock;
static std::vector<int> g_workers;

Thread* Thread_Create(std::function<void()> func) {
    auto* t = new Thread;
    t->thread = std::thread([body = std::move(func)]() {
        int tid = (int) gettid();
        {
            std::lock_guard<std::mutex> lock(g_workersLock);
            g_workers.push_back(tid);
        }
        body();
        std::lock_guard<std::mutex> lock(g_workersLock);
        for (size_t i = 0; i < g_workers.size(); i++) {
            if (g_workers[i] == tid) { g_workers.erase(g_workers.begin() + (long) i); break; }
        }
    });
    return t;
}

void Thread_Free(Thread* thread) {
    if (thread->thread.joinable()) thread->thread.detach();
    delete thread;
}

void Thread_Wait(Thread* thread) {
    if (thread->thread.joinable()) thread->thread.join();
}

struct Semaphore {
    std::mutex lock;
    std::condition_variable cv;
    int count = 0;
};

Semaphore* Semaphore_Create() { return new Semaphore; }
void Semaphore_Free(Semaphore* sema) { delete sema; }

void Semaphore_Reset(Semaphore* sema) {
    std::lock_guard<std::mutex> lock(sema->lock);
    sema->count = 0;
}

void Semaphore_Wait(Semaphore* sema) {
    std::unique_lock<std::mutex> lock(sema->lock);
    sema->cv.wait(lock, [sema] { return sema->count > 0; });
    sema->count--;
}

bool Semaphore_TryWait(Semaphore* sema, int timeout_ms) {
    std::unique_lock<std::mutex> lock(sema->lock);
    if (timeout_ms == 0) {
        if (sema->count == 0) return false;
    } else if (!sema->cv.wait_for(lock, std::chrono::milliseconds(timeout_ms), [sema] { return sema->count > 0; })) {
        return false;
    }
    sema->count--;
    return true;
}

void Semaphore_Post(Semaphore* sema, int count) {
    {
        std::lock_guard<std::mutex> lock(sema->lock);
        sema->count += count;
    }
    if (count == 1) sema->cv.notify_one(); else sema->cv.notify_all();
}

struct Mutex {
    std::mutex mutex;
};

Mutex* Mutex_Create() { return new Mutex; }
void Mutex_Free(Mutex* mutex) { delete mutex; }
void Mutex_Lock(Mutex* mutex) { mutex->mutex.lock(); }
void Mutex_Unlock(Mutex* mutex) { mutex->mutex.unlock(); }
bool Mutex_TryLock(Mutex* mutex) { return mutex->mutex.try_lock(); }

void Sleep(u64 usecs) { usleep((useconds_t) usecs); }

u64 GetMSCount() {
    return (u64) std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
}

u64 GetUSCount() {
    return (u64) std::chrono::duration_cast<std::chrono::microseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
}

/* The game wrote its save memory: keep a copy; the emu thread writes it to disk a second later. */
void WriteNDSSave(const u8* savedata, u32 savelen, u32 writeoffset, u32 writelen, void* userdata) {
    std::lock_guard<std::mutex> lock(g.saveLock);
    if (g.saveData.size() != savelen) g.saveData.assign(savedata, savedata + savelen);
    else if (writeoffset < savelen) {
        u32 end = writeoffset + writelen;
        if (end > savelen || end < writeoffset) {
            g.saveData.assign(savedata, savedata + savelen);
        } else {
            memcpy(g.saveData.data() + writeoffset, savedata + writeoffset, writelen);
        }
    }
    g.saveDirty = true;
    g.framesSinceSaveWrite = 0;
}

void WriteGBASave(const u8*, u32, u32, u32, void*) {}
void WriteFirmware(const Firmware&, u32, u32, void*) {}
void WriteDateTime(int, int, int, int, int, int, void*) {}

void MP_Begin(void*) {}
void MP_End(void*) {}
int MP_SendPacket(u8*, int, u64, void*) { return 0; }
int MP_RecvPacket(u8*, u64*, void*) { return 0; }
int MP_SendCmd(u8*, int, u64, void*) { return 0; }
int MP_SendReply(u8*, int, u64, u16, void*) { return 0; }
int MP_SendAck(u8*, int, u64, void*) { return 0; }
int MP_RecvHostPacket(u8*, u64*, void*) { return 0; }
u16 MP_RecvReplies(u8*, u64, u16, void*) { return 0; }
int Net_SendPacket(u8*, int, void*) { return 0; }
int Net_RecvPacket(u8*, void*) { return 0; }

void Camera_Start(int, void*) {}
void Camera_Stop(int, void*) {}
void Camera_CaptureFrame(int, u32* frame, int width, int height, bool yuv, void*) {
    memset(frame, 0, (size_t) width * height * (yuv ? 2 : 4));
}

void Mic_Start(void*) {}
void Mic_Stop(void*) {}
int Mic_ReadInput(s16* data, int maxlength, void*) {
    memset(data, 0, (size_t) maxlength * sizeof(s16));
    return maxlength;
}

struct AACDecoder {};
AACDecoder* AAC_Init() { return nullptr; }
void AAC_DeInit(AACDecoder*) {}
bool AAC_Configure(AACDecoder*, int, int) { return false; }
bool AAC_DecodeFrame(AACDecoder*, const void*, int, void*, int) { return false; }

bool Addon_KeyDown(KeyType, void*) { return false; }
void Addon_RumbleStart(u32, void*) {}
void Addon_RumbleStop(void*) {}
float Addon_MotionQuery(MotionQueryType, void*) { return 0.f; }

DynamicLibrary* DynamicLibrary_Load(const char* lib) { return reinterpret_cast<DynamicLibrary*>(dlopen(lib, RTLD_NOW | RTLD_LOCAL)); }
void DynamicLibrary_Unload(DynamicLibrary* lib) { if (lib) dlclose(lib); }
void* DynamicLibrary_LoadFunction(DynamicLibrary* lib, const char* name) { return lib ? dlsym(lib, name) : nullptr; }

} // namespace melonDS::Platform

/* ---- loading -------------------------------------------------------------------------------------- */

/*
 * A ROM from the library is open as a document descriptor and named "/proc/self/fd/N" (see RomMount). Android's
 * storage refuses to open that name again, so it is read through the descriptor itself, by position.
 */
static bool read_descriptor(int fd, std::unique_ptr<u8[]>& data, u32& length, size_t maxLength) {
    struct stat st;
    if (fstat(fd, &st) != 0 || st.st_size <= 0 || (size_t) st.st_size > maxLength) return false;
    size_t size = (size_t) st.st_size;
    data = std::make_unique<u8[]>(size);
    size_t done = 0;
    while (done < size) {
        ssize_t n = pread(fd, data.get() + done, size - done, (off_t) done);
        if (n < 0 && errno == EINTR) continue;
        if (n <= 0) break;
        done += (size_t) n;
    }
    if (done != size) { data.reset(); return false; }
    length = (u32) size;
    return true;
}

static bool read_whole(const std::string& path, std::unique_ptr<u8[]>& data, u32& length, size_t maxLength) {
    static const std::string fdPrefix = "/proc/self/fd/";
    if (path.compare(0, fdPrefix.size(), fdPrefix) == 0) {
        int fd = atoi(path.c_str() + fdPrefix.size());
        if (fd >= 0 && read_descriptor(fd, data, length, maxLength)) return true;
        LOGE("cannot read descriptor %d: %s", fd, strerror(errno));
        return false;
    }
    FILE* file = fopen(path.c_str(), "rb");
    if (!file) return false;
    bool ok = false;
    if (fseeko(file, 0, SEEK_END) == 0) {
        off_t size = ftello(file);
        if (size > 0 && (size_t) size <= maxLength && fseeko(file, 0, SEEK_SET) == 0) {
            data = std::make_unique<u8[]>((size_t) size);
            ok = fread(data.get(), 1, (size_t) size, file) == (size_t) size;
            length = (u32) size;
        }
    }
    fclose(file);
    if (!ok) data.reset();
    return ok;
}

/* The player's own BIOS or firmware file from the system folder, if it is the right size. */
template <size_t N>
static std::unique_ptr<std::array<u8, N>> user_bios(const char* name) {
    std::unique_ptr<u8[]> data;
    u32 length = 0;
    if (!read_whole(g.systemDir + "/" + name, data, length, N) || length != N) return nullptr;
    auto image = std::make_unique<std::array<u8, N>>();
    memcpy(image->data(), data.get(), N);
    return image;
}

static void set_clock(void) {
    time_t now = time(nullptr);
    struct tm local;
    localtime_r(&now, &local);
    g.nds->RTC.SetDateTime(local.tm_year + 1900, local.tm_mon + 1, local.tm_mday, local.tm_hour, local.tm_min, local.tm_sec);
}

/* Resets the console and starts the game, straight into it unless a real BIOS and firmware can boot it. */
static void boot(void) {
    g.nds->Reset();
    set_clock();
    if (g.nds->NeedsDirectBoot()) g.nds->SetupDirectBoot(g.romName);
    g.nds->Start();
}

static void reset_state(void) {
    if (g.nds) {
        g.nds->Stop();
        g.nds.reset();
    }
    egl_down();
    free(g.screens[0]);
    free(g.screens[1]);
    g.screens[0] = g.screens[1] = nullptr;
    g.loaded = false;
    g.glActive = false;
    g.threadedActive = false;
    g.frameCounter = 0;
    g.keys = 0;
    g.frameW = SCREEN_W;
    g.frameH = SCREEN_H;
    g.scratch.reset();
    g.scratchBuffer.clear();
    g.scratchBuffer.shrink_to_fit();
    {
        std::lock_guard<std::mutex> lock(g.saveLock);
        g.saveData.clear();
        g.saveDirty = false;
    }
    g_touchDown = false;
    g_lidClosed = false;
}

static std::string jstring_to(JNIEnv* env, jstring value) {
    if (!value) return std::string();
    const char* chars = env->GetStringUTFChars(value, nullptr);
    std::string out = chars ? chars : "";
    if (chars) env->ReleaseStringUTFChars(value, chars);
    return out;
}

/* ---- core_api.h ------------------------------------------------------------------------------------ */

extern "C" {

bool gbaduo_core_loaded(void) { return g.loaded; }

const void* gbaduo_rom(size_t* size) {
    if (size) *size = 0;
    return nullptr;
}

const char* gbaduo_game_path(void) { return g.loaded ? g.romPath.c_str() : nullptr; }

/* Takes a state into the scratch buffer; its length, or 0. A state is about 19 MB (main RAM is kept at its 16 MB DSi size). */
static size_t take_state(void) {
    if (!g.loaded) return 0;
    if (g.scratchBuffer.empty()) g.scratchBuffer.resize(Savestate::DEFAULT_SIZE);
    g.scratch = std::make_unique<Savestate>(g.scratchBuffer.data(), (u32) g.scratchBuffer.size(), true);
    if (g.scratch->Error) return 0;
    if (!g.nds->DoSavestate(g.scratch.get()) || g.scratch->Error) return 0;
    g.scratch->Finish();
    return g.scratch->Length();
}

size_t gbaduo_state_size(void) {
    size_t length = take_state();
    // Room to grow: a state's size changes a little with what the game is doing.
    return length ? length + 256 * 1024 : 0;
}

/* Written straight into [buffer]: a state is ~19 MB, and going through the scratch buffer copied it once more. */
bool gbaduo_state_save(void* buffer, size_t size) {
    if (!g.loaded || !buffer || size < 0x10) return false;
    Savestate state(buffer, (u32) size, true); // not its own buffer: too small fails instead of growing
    if (state.Error) return false;
    if (!g.nds->DoSavestate(&state) || state.Error) return false;
    state.Finish();
    size_t length = state.Length();
    if (!length || length > size) return false;
    if (size > length) memset((uint8_t*) buffer + length, 0, size - length);
    return true;
}

bool gbaduo_state_load(const void* buffer, size_t size) {
    if (!g.loaded || size < 0x10) return false;
    // The state's own length is in its header (rewind hands back a padded buffer).
    uint32_t length;
    memcpy(&length, (const uint8_t*) buffer + 8, 4);
    if (length < 0x10 || length > size) return false;
    size = length;
    // Savestate reads from its buffer: hand it a copy it may keep while it reads.
    std::unique_ptr<uint8_t[]> copy(new uint8_t[size]);
    memcpy(copy.get(), buffer, size);
    Savestate state(copy.get(), (u32) size, false);
    if (state.Error) return false;
    bool ok = g.nds->DoSavestate(&state) && !state.Error;
    if (ok) set_clock();
    return ok;
}

void gbaduo_cheats_reset(void) {
    if (g.loaded) g.nds->AREngine.Cheats.clear();
}

/* One Action Replay DS code: lines "XXXXXXXX YYYYYYYY" joined by '+'. */
void gbaduo_cheat_set(unsigned index, bool enabled, const char* code) {
    if (!g.loaded || !code || !code[0]) return;
    ARCode cheat;
    cheat.Parent = nullptr;
    cheat.Enabled = enabled;
    const char* p = code;
    while (*p) {
        char* end = nullptr;
        unsigned long word = strtoul(p, &end, 16);
        if (end == p) { p++; continue; }
        cheat.Code.push_back((u32) word);
        p = end;
    }
    if (cheat.Code.size() % 2) cheat.Code.push_back(0);
    auto& cheats = g.nds->AREngine.Cheats;
    if (index < cheats.size()) cheats[index] = std::move(cheat);
    else cheats.push_back(std::move(cheat));
}

/* ---- bus.h ----------------------------------------------------------------------------------------------- */

int gbaduo_bus_platform(void) { return g.loaded ? GBADUO_BUS_NDS : GBADUO_BUS_NONE; }

/* Main RAM at 0x02000000 (mirrored to 0x02FFFFFF) and the ARM9 data TCM where RetroAchievements puts it. */
static uint8_t* bus_byte(uint32_t address) {
    if (!g.loaded) return nullptr;
    if ((address & 0xFF000000u) == MAIN_RAM_BASE) return g.nds->MainRAM + (address & g.nds->MainRAMMask);
    if (address >= DTCM_PSEUDO_BASE && address < DTCM_PSEUDO_BASE + DTCM_SIZE) {
        return g.nds->ARM9.DTCM + (address - DTCM_PSEUDO_BASE);
    }
    return nullptr;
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

/* The cartridge's four-letter game code, "A2DE" for New Super Mario Bros. (USA). */
void gbaduo_bus_game_code(char out[GBADUO_GAME_CODE_SIZE]) {
    memset(out, 0, GBADUO_GAME_CODE_SIZE);
    if (g.loaded) snprintf(out, GBADUO_GAME_CODE_SIZE, "%s", g.gameCode);
}

uint32_t gbaduo_bus_crc32(void) { return g.loaded ? g.crc32 : 0; }

void gbaduo_bus_write8(uint32_t address, uint8_t value) {
    uint8_t* p = bus_byte(address);
    if (p) *p = value;
}

} // extern "C"

/* ---- NativeCore ------------------------------------------------------------------------------------- */

#define NATIVE(name) Java_com_khumam_gbaduo_emu_NativeCore_##name

extern "C" {

/*
 * Starts the DS ROM at [romPath] with its save memory at [savePath]. [systemDir] may hold the player's own
 * bios7.bin, bios9.bin and firmware.bin (melonDS's free BIOS and a generated firmware run without them).
 * [crc32] is the ROM's identity as the app worked it out; 0 has it worked out here.
 */
bool dsduo_load(const std::string& romPath, const std::string& savePath, const std::string& systemDir, uint32_t crc32) {
    if (g.loaded) return false;
    reset_state();
    g.romPath = romPath;
    g.savePath = savePath;
    g.systemDir = systemDir;
    size_t slash = g.romPath.find_last_of('/');
    g.romName = slash == std::string::npos ? g.romPath : g.romPath.substr(slash + 1);

    std::unique_ptr<u8[]> rom;
    u32 romLength = 0;
    if (!read_whole(g.romPath, rom, romLength, 0x20000000u)) {
        LOGE("cannot read %s", g.romPath.c_str());
        return false;
    }
    g.crc32 = crc32 ? crc32 : (uint32_t) ::crc32(0L, rom.get(), romLength);
    if (romLength >= 0x10) {
        memcpy(g.gameCode, rom.get() + 0x0C, 4);
        for (int i = 0; i < 4; i++) if ((unsigned char) g.gameCode[i] < 0x20 || (unsigned char) g.gameCode[i] > 0x7E) g.gameCode[i] = '_';
        g.gameCode[4] = '\0';
    }

    std::unique_ptr<u8[]> save;
    u32 saveLength = 0;
    read_whole(g.savePath, save, saveLength, 0x4000000u);
    if (save && saveLength) {
        std::lock_guard<std::mutex> lock(g.saveLock);
        g.saveData.assign(save.get(), save.get() + saveLength);
    }

    NDSCart::NDSCartArgs cartArgs;
    cartArgs.SRAM = std::move(save);
    cartArgs.SRAMLength = saveLength;
    auto cart = NDSCart::ParseROM(std::move(rom), romLength, nullptr, std::move(cartArgs));
    if (!cart) {
        LOGE("not a DS ROM: %s", g.romPath.c_str());
        reset_state();
        return false;
    }

    Settings settings;
    {
        std::lock_guard<std::mutex> lock(g_settingsLock);
        settings = g_settings;
        g_settingsChanged = false;
    }

    NDSArgs args;
    auto bios9 = user_bios<ARM9BIOSSize>("bios9.bin");
    auto bios7 = user_bios<ARM7BIOSSize>("bios7.bin");
    if (bios9 && bios7) {
        args.ARM9BIOS = std::move(bios9);
        args.ARM7BIOS = std::move(bios7);
        LOGI("the player's own DS BIOS");
    }
    std::unique_ptr<u8[]> firmware;
    u32 firmwareLength = 0;
    if (read_whole(g.systemDir + "/firmware.bin", firmware, firmwareLength, 0x80000u) &&
        (firmwareLength == 0x20000 || firmwareLength == 0x40000 || firmwareLength == 0x80000)) {
        args.Firmware = Firmware(firmware.get(), firmwareLength);
        LOGI("the player's own firmware");
    }
    if (!settings.jit) args.JIT = std::nullopt;
#ifdef VDP_DESKTOP
    // Fast memory catches the game's bad reads with a handler that takes every bad read of the process for the game's.
    // Desktop Java makes such reads on purpose, on its own threads: the desktop build has no such handler.
    if (args.JIT) args.JIT->FastMemory = false;
#endif
    args.Interpolation = settings.interpolation ? AudioInterpolation::Cosine : AudioInterpolation::None;
    args.OutputSampleRate = g.outRate;

    g.nds = std::make_unique<NDS>(std::move(args), nullptr);
    g.nds->SetNDSCart(std::move(cart));
    g.nds->SPU.SetOutputSampleRate(g.outRate);

    size_t bytes = (size_t) SCREEN_W * MAX_SCALE * SCREEN_H * MAX_SCALE * 4;
    g.screens[0] = (uint32_t*) calloc(1, bytes);
    g.screens[1] = (uint32_t*) calloc(1, bytes);
    if (!g.screens[0] || !g.screens[1]) {
        reset_state();
        return false;
    }
    for (size_t i = 0; i < bytes / 4; i++) g.screens[0][i] = g.screens[1][i] = 0xFF000000u;

    g.loaded = true;
    apply_renderer(settings);
    boot();
    LOGI("loaded %s (%s, crc32 %08X), %s renderer x%d", g.romName.c_str(), g.gameCode, g.crc32,
         g.glActive ? "OpenGL" : "software", g.glScale);
    return true;
}

JNIEXPORT jboolean JNICALL
NATIVE(loadFile)(JNIEnv* env, jobject, jstring romPath, jstring savePath, jstring systemDir, jlong crc32) {
    return dsduo_load(jstring_to(env, romPath), jstring_to(env, savePath), jstring_to(env, systemDir), (uint32_t) crc32)
        ? JNI_TRUE : JNI_FALSE;
}

static void run_frame_with(uint32_t keys, int touchX, int touchY, bool touchDown) {
    apply_settings_if_changed();
    g.keys = (uint32_t) keys;
    g.touchX = touchX;
    g.touchY = touchY;
    g.touchDown = touchDown;
    g.nds->SetKeyMask(~(uint32_t) keys & 0xFFFu);
    if (touchDown) g.nds->TouchScreen((u16) touchX, (u16) touchY);
    else g.nds->ReleaseScreen();
    bool lid = g_lidClosed;
    if (lid != g.nds->IsLidClosed()) g.nds->SetLidClosed(lid);
    g.nds->RunFrame();
    if (!g_skipReadback.exchange(false)) {
        if (g.glActive) gl_read_frame(); else soft_read_frame();
    }
    g.frameCounter++;
    bool dirty;
    {
        std::lock_guard<std::mutex> lock(g.saveLock);
        dirty = g.saveDirty && ++g.framesSinceSaveWrite >= SAVE_FLUSH_FRAMES;
    }
    if (dirty) flush_save(false);
}

void dsduo_run_frame(uint32_t keys) {
    if (!g.loaded) return;
    run_frame_with(keys, g_touchX.load(), g_touchY.load(), g_touchDown.load());
}

/* ---- rewind (ds_rewind.h) ---- */

void dsduo_replay_frame(uint32_t keys, int touchX, int touchY, bool touchDown) {
    if (!g.loaded) return;
    run_frame_with(keys, touchX, touchY, touchDown);
}

void dsduo_last_input(uint32_t* keys, int* touchX, int* touchY, bool* touchDown) {
    *keys = g.keys;
    *touchX = g.touchX;
    *touchY = g.touchY;
    *touchDown = g.touchDown;
}

void dsduo_picture_take(uint16_t* out) {
    int step = g.frameW / SCREEN_W;
    if (step < 1) step = 1;
    for (int s = 0; s < 2; s++) {
        const uint32_t* src = g.screens[s];
        uint16_t* dst = out + s * DSDUO_PIC_W * DSDUO_PIC_H;
        if (!src) { memset(dst, 0, DSDUO_PIC_W * DSDUO_PIC_H * 2); continue; }
        for (int y = 0; y < DSDUO_PIC_H; y++) {
            const uint32_t* row = src + (size_t) y * step * g.frameW;
            for (int x = 0; x < DSDUO_PIC_W; x++) {
                uint32_t p = row[x * step]; // RGBA bytes: R lowest
                *dst++ = (uint16_t) (((p & 0xF8u) << 8) | ((p >> 5) & 0x07E0u) | ((p >> 19) & 0x1Fu));
            }
        }
    }
}

void dsduo_picture_show(const uint16_t* in) {
    for (int s = 0; s < 2; s++) {
        uint32_t* dst = g.screens[s];
        if (!dst) continue;
        const uint16_t* src = in + s * DSDUO_PIC_W * DSDUO_PIC_H;
        for (int i = 0; i < DSDUO_PIC_W * DSDUO_PIC_H; i++) {
            uint32_t p = src[i];
            uint32_t r = (p >> 11) & 0x1F, gr = (p >> 5) & 0x3F, b = p & 0x1F;
            r = (r << 3) | (r >> 2); gr = (gr << 2) | (gr >> 4); b = (b << 3) | (b >> 2);
            dst[i] = 0xFF000000u | (b << 16) | (gr << 8) | r;
        }
    }
    g.frameW = SCREEN_W;
    g.frameH = SCREEN_H;
    // Reads of the OpenGL renderer still on their way are of frames from before: drop them, so this picture stays
    // until a frame after it is read back.
    if (g.glActive) gl_drop_reads();
}

void dsduo_audio_discard(void) {
    if (!g.loaded) return;
    static s16 drop[1024 * 2];
    while (g.nds->SPU.ReadOutput(drop, 1024) > 0) {}
}

JNIEXPORT void JNICALL
NATIVE(runFrame)(JNIEnv*, jobject, jint keys) {
    dsduo_run_frame((uint32_t) keys);
}

/* Emu thread: the next frame won't be shown, so its picture isn't read back (fast-forward's skipped frames). */
JNIEXPORT void JNICALL
NATIVE(skipNextReadback)(JNIEnv*, jobject) {
    g_skipReadback = true;
}

/* Any thread: the stylus on the bottom screen at ([x], [y]) in DS pixels (0-255, 0-191), or lifted. */
JNIEXPORT void JNICALL
NATIVE(setTouch)(JNIEnv*, jobject, jint x, jint y, jboolean down) {
    g_touchX = x < 0 ? 0 : x > 255 ? 255 : x;
    g_touchY = y < 0 ? 0 : y > 191 ? 191 : y;
    g_touchDown = down == JNI_TRUE;
}

/* Any thread: closes or opens the DS's lid (games that sleep with the lid shut do). */
JNIEXPORT void JNICALL
NATIVE(setLidClosed)(JNIEnv*, jobject, jboolean closed) {
    g_lidClosed = closed == JNI_TRUE;
}

/*
 * Any thread, game loaded or not: setting [key] to [value] (see DsSettings): "renderer" software|opengl,
 * "scale" 1-8, "better_polygons" on|off, "threaded" on|off, "jit" on|off (from the next game),
 * "interpolation" on|off. A running game picks it up at its next frame.
 */
void dsduo_set_option(const std::string& k, const std::string& v, bool hasValue) {
    bool on = v == "on" || v == "true" || v == "enabled";
    std::lock_guard<std::mutex> lock(g_settingsLock);
    if (k == "renderer") g_settings.opengl = v == "opengl";
    else if (k == "scale") {
        int s = atoi(v.c_str());
        g_settings.scale = s < 1 ? 1 : s > MAX_SCALE ? MAX_SCALE : s;
    } else if (k == "better_polygons") g_settings.betterPolygons = on;
    else if (k == "threaded") g_settings.threaded = hasValue ? on : true;
    else if (k == "jit") g_settings.jit = hasValue ? on : true;
    else if (k == "interpolation") g_settings.interpolation = on;
    else return;
    g_settingsChanged = true;
}

JNIEXPORT void JNICALL
NATIVE(setOption)(JNIEnv* env, jobject, jstring key, jstring value) {
    dsduo_set_option(jstring_to(env, key), jstring_to(env, value), value != nullptr);
}

/* What renders now: 0 software, else the OpenGL renderer's scale (1-8). */
JNIEXPORT jint JNICALL
NATIVE(activeScale)(JNIEnv*, jobject) {
    return g.loaded && g.glActive ? g.glScale : 0;
}

JNIEXPORT jdouble JNICALL
NATIVE(frameRate)(JNIEnv*, jobject) {
    return g.loaded ? DS_FPS : 0.0;
}

/* A cartridge has no discs. */
JNIEXPORT jint JNICALL NATIVE(discCount)(JNIEnv*, jobject) { return g.loaded ? 1 : 0; }
JNIEXPORT jint JNICALL NATIVE(discIndex)(JNIEnv*, jobject) { return 0; }
JNIEXPORT jstring JNICALL NATIVE(discLabel)(JNIEnv*, jobject, jint) { return nullptr; }
JNIEXPORT jboolean JNICALL NATIVE(setDisc)(JNIEnv*, jobject, jint) { return JNI_FALSE; }

JNIEXPORT jboolean JNICALL NATIVE(setLayerDepth)(JNIEnv*, jobject, jboolean) { return JNI_FALSE; }

JNIEXPORT void JNICALL
NATIVE(layerWorld)(JNIEnv* env, jobject, jintArray out) {
    jint xy[2] = {0, 0};
    env->SetIntArrayRegion(out, 0, 2, xy);
}

/* Screen [screen]'s picture (0 top, 1 bottom): RGBA8888, frameWidth x frameHeight, no row padding. */
JNIEXPORT jobject JNICALL
NATIVE(screenBuffer)(JNIEnv* env, jobject, jint screen) {
    if (screen < 0 || screen > 1 || !g.screens[screen]) return nullptr;
    return env->NewDirectByteBuffer(g.screens[screen], (jlong) SCREEN_W * MAX_SCALE * SCREEN_H * MAX_SCALE * 4);
}

/* The top screen's picture, for what only ever shows one picture (snapshots, Studio). */
JNIEXPORT jobject JNICALL
NATIVE(videoBuffer)(JNIEnv* env, jobject thiz) {
    return NATIVE(screenBuffer)(env, thiz, 0);
}

/* The size each screen's picture is drawn at now: 256x192 times the OpenGL renderer's scale. */
JNIEXPORT jint JNICALL NATIVE(frameWidth)(JNIEnv*, jobject) { return g.loaded ? g.frameW : 0; }
JNIEXPORT jint JNICALL NATIVE(frameHeight)(JNIEnv*, jobject) { return g.loaded ? g.frameH : 0; }

JNIEXPORT jint JNICALL NATIVE(setWide)(JNIEnv*, jobject, jint, jint) { return g.loaded ? SCREEN_W : 0; }
JNIEXPORT void JNICALL NATIVE(setWideProbe)(JNIEnv*, jobject, jint, jint) {}
JNIEXPORT jfloat JNICALL NATIVE(wideCoverage)(JNIEnv*, jobject) { return 0.f; }
JNIEXPORT jboolean JNICALL NATIVE(wideShown)(JNIEnv*, jobject) { return JNI_FALSE; }
JNIEXPORT jfloat JNICALL NATIVE(wideMatch)(JNIEnv*, jobject) { return 0.f; }
JNIEXPORT jint JNICALL NATIVE(videoWidth)(JNIEnv*, jobject) { return g.loaded ? SCREEN_W : 0; }
JNIEXPORT jint JNICALL NATIVE(videoHeight)(JNIEnv*, jobject) { return g.loaded ? SCREEN_H : 0; }

/*
 * Between frames: the rate AudioOut wants the samples at; melonDS resamples to it. AudioOut steers the rate by a
 * fraction of a percent nearly every frame to keep the speaker's buffer level: that goes in as a skew on the
 * resampler. SetOutputSampleRate empties melonDS's output buffer, which every frame dropped sound and crackled.
 */
JNIEXPORT void JNICALL
NATIVE(setAudioRate)(JNIEnv*, jobject, jdouble rate) {
    if (rate < 8000.0 || rate > 192000.0) return;
    if (!g.loaded) {
        g.outRate = rate;
        return;
    }
    double ratio = rate / g.outRate;
    if (ratio > 0.98 && ratio < 1.02) {
        g.nds->SPU.SetOutputSkew(g.outRate / rate);
    } else {
        g.outRate = rate;
        g.nds->SPU.SetOutputSkew(1.0);
        g.nds->SPU.SetOutputSampleRate(rate);
    }
}

/* The ids of melonDS's own threads running now (the software renderer's); empty without any. */
JNIEXPORT jintArray JNICALL
NATIVE(workerThreads)(JNIEnv* env, jobject) {
    std::vector<int> ids;
    {
        std::lock_guard<std::mutex> lock(melonDS::Platform::g_workersLock);
        ids = melonDS::Platform::g_workers;
    }
    jintArray out = env->NewIntArray((jsize) ids.size());
    if (out && !ids.empty()) env->SetIntArrayRegion(out, 0, (jsize) ids.size(), ids.data());
    return out;
}

#define AUDIO_MAX_FRAMES 4096
static s16 g_audioScratch[AUDIO_MAX_FRAMES * 2];

/* The sound made since the last call, stereo interleaved at the setAudioRate rate; the frames written. */
JNIEXPORT jint JNICALL
NATIVE(audio)(JNIEnv* env, jobject, jshortArray out) {
    if (!g.loaded) return 0;
    jsize capacity = env->GetArrayLength(out);
    int maxFrames = capacity / 2;
    if (maxFrames > AUDIO_MAX_FRAMES) maxFrames = AUDIO_MAX_FRAMES;
    int produced = g.nds->SPU.ReadOutput(g_audioScratch, maxFrames);
    if (produced > 0) env->SetShortArrayRegion(out, 0, produced * 2, g_audioScratch);
    return produced;
}

/* For the desktop test: screen [screen]'s picture now, and its size. */
const uint32_t* dsduo_screen(int screen, int* width, int* height) {
    *width = g.frameW;
    *height = g.frameH;
    return screen >= 0 && screen < 2 ? g.screens[screen] : nullptr;
}

void dsduo_unload(void) {
    if (!g.loaded) return;
    flush_save(false);
    reset_state();
}

/* Restarts the game, like switching the DS off and on (the save memory stays). */
JNIEXPORT void JNICALL
NATIVE(reset)(JNIEnv*, jobject) {
    if (!g.loaded) return;
    flush_save(false);
    boot();
}

/* Writes the save the game made just now, without waiting for the next look at it. For a paused game, whose save is about to be copied. */
JNIEXPORT void JNICALL
NATIVE(flushSave)(JNIEnv*, jobject) {
    if (g.loaded) flush_save(false);
}

JNIEXPORT jboolean JNICALL
NATIVE(saveState)(JNIEnv* env, jobject, jstring path) {
    size_t length = take_state();
    if (!length) return JNI_FALSE;
    std::string p = jstring_to(env, path);
    return !p.empty() && write_file(p.c_str(), g.scratch->Buffer(), length) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
NATIVE(loadState)(JNIEnv* env, jobject, jstring path) {
    if (!g.loaded) return JNI_FALSE;
    std::unique_ptr<u8[]> data;
    u32 length = 0;
    if (!read_whole(jstring_to(env, path), data, length, 0x10000000u)) return JNI_FALSE;
    return gbaduo_state_load(data.get(), length) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
NATIVE(gameCode)(JNIEnv* env, jobject) {
    return env->NewStringUTF(g.loaded ? g.gameCode : "");
}

JNIEXPORT jlong JNICALL NATIVE(crc32)(JNIEnv*, jobject) { return (jlong) gbaduo_bus_crc32(); }
JNIEXPORT jint JNICALL NATIVE(rawRead8)(JNIEnv*, jobject, jlong address) { return (jint) gbaduo_bus_read8((uint32_t) address); }
JNIEXPORT jint JNICALL NATIVE(rawRead16)(JNIEnv*, jobject, jlong address) { return (jint) gbaduo_bus_read16((uint32_t) address); }
JNIEXPORT jlong JNICALL NATIVE(rawRead32)(JNIEnv*, jobject, jlong address) { return (jlong) gbaduo_bus_read32((uint32_t) address); }
JNIEXPORT jlong JNICALL NATIVE(frameCounter)(JNIEnv*, jobject) { return (jlong) g.frameCounter; }

/* A copy of main RAM (0x02000000-0x023FFFFF) for the debug tools. */
JNIEXPORT jbyteArray JNICALL
NATIVE(readRam)(JNIEnv* env, jobject, jlong address, jint length) {
    if (!g.loaded) {
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "No DS game loaded");
        return nullptr;
    }
    jlong offset = address >= (jlong) MAIN_RAM_BASE ? address - (jlong) MAIN_RAM_BASE : address;
    if (length <= 0 || offset < 0 || offset >= (jlong) MAIN_RAM_SIZE || (jlong) length > (jlong) MAIN_RAM_SIZE - offset) {
        env->ThrowNew(env->FindClass("java/lang/IllegalArgumentException"), "Invalid DS RAM range");
        return nullptr;
    }
    jbyteArray result = env->NewByteArray(length);
    if (!result) return nullptr;
    env->SetByteArrayRegion(result, 0, length, (const jbyte*) (g.nds->MainRAM + offset));
    return result;
}

JNIEXPORT void JNICALL
NATIVE(unload)(JNIEnv*, jobject) {
    if (!g.loaded) return;
    flush_save(false);
    reset_state();
}

/* The core is built into this library: always there. */
JNIEXPORT jboolean JNICALL
NATIVE(selfTest)(JNIEnv*, jobject) {
    return JNI_TRUE;
}

} // extern "C"
