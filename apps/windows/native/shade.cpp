// The phone app's slang shader chain, run off screen: a picture in, the shaded one out, both plain RGBA in memory.
// JNI for desktop.Shade. All of it belongs to the one thread that opened it.
#define ReadFile SlangReadFile   // Windows has a function of that name
#include "slang_chain.h"
#undef ReadFile

#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES3/gl3.h>
#include <jni.h>

namespace {

struct Shade {
    EGLDisplay display = EGL_NO_DISPLAY;
    EGLSurface surface = EGL_NO_SURFACE;
    EGLContext context = EGL_NO_CONTEXT;
    GLuint input = 0, output = 0, target = 0;
    int width = 0, height = 0;          // of input
    int outWidth = 0, outHeight = 0;
};

GLuint texture(GLint filter) {
    GLuint id = 0;
    glGenTextures(1, &id);
    glBindTexture(GL_TEXTURE_2D, id);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filter);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filter);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    return id;
}

void close(Shade* s) {
    if (s->context != EGL_NO_CONTEXT) {
        eglMakeCurrent(s->display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        eglDestroyContext(s->display, s->context);
    }
    if (s->surface != EGL_NO_SURFACE) eglDestroySurface(s->display, s->surface);
    delete s;
}

}  // namespace

extern "C" {

// 0 when the graphics driver has no OpenGL ES 3.
JNIEXPORT jlong JNICALL Java_desktop_Shade_open(JNIEnv*, jobject) {
    Shade* s = new Shade();
    s->display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    const EGLint wanted[] = {EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR, EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_NONE};
    const EGLint size[] = {EGL_WIDTH, 16, EGL_HEIGHT, 16, EGL_NONE};
    EGLConfig config = nullptr;
    EGLint count = 0;
    bool ok = eglInitialize(s->display, nullptr, nullptr) && eglBindAPI(EGL_OPENGL_ES_API) &&
              eglChooseConfig(s->display, wanted, &config, 1, &count) && count > 0;
    // Some presets need 3.1 and more.
    for (EGLint minor = 2; ok && minor >= 0 && s->context == EGL_NO_CONTEXT; minor--) {
        const EGLint version[] = {EGL_CONTEXT_MAJOR_VERSION, 3, EGL_CONTEXT_MINOR_VERSION, minor, EGL_NONE};
        s->context = eglCreateContext(s->display, config, EGL_NO_CONTEXT, version);
    }
    if (ok) s->surface = eglCreatePbufferSurface(s->display, config, size);
    if (!ok || s->context == EGL_NO_CONTEXT || !eglMakeCurrent(s->display, s->surface, s->surface, s->context)) {
        close(s);
        return 0;
    }
    s->input = texture(GL_NEAREST);
    s->output = texture(GL_NEAREST);
    glGenFramebuffers(1, &s->target);
    return reinterpret_cast<jlong>(s);
}

// Draws the picture at address [in] through [chain] into the memory at [out]; the top row first in both.
JNIEXPORT jboolean JNICALL Java_desktop_Shade_draw(JNIEnv*, jobject, jlong handle, jlong chain, jlong in, jint width, jint height,
                                                   jlong out, jint outWidth, jint outHeight, jint frame) {
    Shade* s = reinterpret_cast<Shade*>(handle);
    glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
    glPixelStorei(GL_PACK_ALIGNMENT, 4);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, s->input);
    if (width != s->width || height != s->height) {
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, width, height, 0, GL_RGBA, GL_UNSIGNED_BYTE, reinterpret_cast<void*>(in));
        s->width = width;
        s->height = height;
    } else {
        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, width, height, GL_RGBA, GL_UNSIGNED_BYTE, reinterpret_cast<void*>(in));
    }
    if (outWidth != s->outWidth || outHeight != s->outHeight) {
        glBindTexture(GL_TEXTURE_2D, s->output);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, outWidth, outHeight, 0, GL_RGBA, GL_UNSIGNED_BYTE, nullptr);
        s->outWidth = outWidth;
        s->outHeight = outHeight;
        glBindTexture(GL_TEXTURE_2D, s->input);
    }
    slang_chain_render(reinterpret_cast<SlangChain*>(chain), s->input, width, height, s->output, outWidth, outHeight, static_cast<uint32_t>(frame));
    glBindFramebuffer(GL_FRAMEBUFFER, s->target);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, s->output, 0);
    bool ok = glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE;
    if (ok) glReadPixels(0, 0, outWidth, outHeight, GL_RGBA, GL_UNSIGNED_BYTE, reinterpret_cast<void*>(out));
    glBindFramebuffer(GL_FRAMEBUFFER, 0);
    return ok;
}

JNIEXPORT void JNICALL Java_desktop_Shade_close(JNIEnv*, jobject, jlong handle) { close(reinterpret_cast<Shade*>(handle)); }

}  // extern "C"
