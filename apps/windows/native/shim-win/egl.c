// The few EGL calls the consoles make, on Windows' own OpenGL: an off-screen OpenGL ES (or desktop OpenGL) context
// from the graphics card's driver. Each context has a hidden window of its own to be made current with.
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>

#include <GL/gl.h>
#include <GL/wglext.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>

/* gles.c: fills in the glSomething functions once a context is current. */
void vdp_gl_resolve(void);

typedef struct { HGLRC context; HWND window; HDC dc; } Context;

static __thread Context* g_current;
static EGLint g_error = EGL_SUCCESS;
static EGLenum g_api = EGL_OPENGL_ES_API;

static EGLBoolean fail(EGLint error) { g_error = error; return EGL_FALSE; }

EGLAPI EGLint EGLAPIENTRY eglGetError(void) { EGLint e = g_error; g_error = EGL_SUCCESS; return e; }
EGLAPI EGLDisplay EGLAPIENTRY eglGetDisplay(EGLNativeDisplayType id) { (void) id; return (EGLDisplay) 1; }
EGLAPI EGLBoolean EGLAPIENTRY eglBindAPI(EGLenum api) { g_api = api; return EGL_TRUE; }
EGLAPI EGLBoolean EGLAPIENTRY eglTerminate(EGLDisplay d) { (void) d; return EGL_TRUE; }

EGLAPI EGLBoolean EGLAPIENTRY eglInitialize(EGLDisplay d, EGLint* major, EGLint* minor) {
    (void) d;
    if (major) *major = 1;
    if (minor) *minor = 5;
    WNDCLASSW type = {.style = CS_OWNDC, .lpfnWndProc = DefWindowProcW, .hInstance = GetModuleHandleW(NULL), .lpszClassName = L"VdpOffscreen"};
    return RegisterClassW(&type) || GetLastError() == ERROR_CLASS_ALREADY_EXISTS ? EGL_TRUE : fail(EGL_NOT_INITIALIZED);
}

EGLAPI EGLBoolean EGLAPIENTRY eglChooseConfig(EGLDisplay d, const EGLint* attribs, EGLConfig* out, EGLint size, EGLint* count) {
    (void) d;
    (void) attribs;
    if (out && size > 0) out[0] = (EGLConfig) 1;
    *count = 1;
    return EGL_TRUE;
}

static bool open_window(Context* c) {
    c->window = CreateWindowExW(0, L"VdpOffscreen", L"", WS_POPUP, 0, 0, 16, 16, NULL, NULL, GetModuleHandleW(NULL), NULL);
    c->dc = c->window ? GetDC(c->window) : NULL;
    if (!c->dc) return false;
    PIXELFORMATDESCRIPTOR format = {.nSize = sizeof(format), .nVersion = 1,
        .dwFlags = PFD_DRAW_TO_WINDOW | PFD_SUPPORT_OPENGL | PFD_DOUBLEBUFFER, .iPixelType = PFD_TYPE_RGBA,
        .cColorBits = 32, .cAlphaBits = 8, .cDepthBits = 24, .cStencilBits = 8};
    int chosen = ChoosePixelFormat(c->dc, &format);
    return chosen && SetPixelFormat(c->dc, chosen, &format);
}

EGLAPI EGLBoolean EGLAPIENTRY eglDestroyContext(EGLDisplay d, EGLContext context) {
    (void) d;
    Context* c = (Context*) context;
    if (!c) return EGL_TRUE;
    if (g_current == c) { wglMakeCurrent(NULL, NULL); g_current = NULL; }
    if (c->context) wglDeleteContext(c->context);
    if (c->dc) ReleaseDC(c->window, c->dc);
    if (c->window) DestroyWindow(c->window);
    free(c);
    return EGL_TRUE;
}

EGLAPI EGLContext EGLAPIENTRY eglCreateContext(EGLDisplay d, EGLConfig config, EGLContext share, const EGLint* attribs) {
    (void) config;
    int major = 3, minor = 0;
    int profile = g_api == EGL_OPENGL_API ? WGL_CONTEXT_CORE_PROFILE_BIT_ARB : WGL_CONTEXT_ES2_PROFILE_BIT_EXT;
    for (const EGLint* a = attribs; a && *a != EGL_NONE; a += 2) {
        if (a[0] == EGL_CONTEXT_MAJOR_VERSION) major = a[1];
        if (a[0] == EGL_CONTEXT_MINOR_VERSION) minor = a[1];
        if (a[0] == EGL_CONTEXT_OPENGL_PROFILE_MASK && a[1] == EGL_CONTEXT_OPENGL_COMPATIBILITY_PROFILE_BIT) profile = WGL_CONTEXT_COMPATIBILITY_PROFILE_BIT_ARB;
    }
    Context* c = calloc(1, sizeof(*c));
    if (!c || !open_window(c)) goto failed;
    // The call that makes a modern context can only be asked for with an old one current.
    HGLRC first = wglCreateContext(c->dc);
    if (!first || !wglMakeCurrent(c->dc, first)) goto failed;
    PFNWGLCREATECONTEXTATTRIBSARBPROC create = (PFNWGLCREATECONTEXTATTRIBSARBPROC) (void*) wglGetProcAddress("wglCreateContextAttribsARB");
    const int wanted[] = {
        WGL_CONTEXT_MAJOR_VERSION_ARB, major, WGL_CONTEXT_MINOR_VERSION_ARB, minor,
        WGL_CONTEXT_PROFILE_MASK_ARB, profile,
        0};
    c->context = create ? create(c->dc, share ? ((Context*) share)->context : NULL, wanted) : NULL;
    wglMakeCurrent(NULL, NULL);
    wglDeleteContext(first);
    if (g_current) wglMakeCurrent(g_current->dc, g_current->context);
    if (c->context) return (EGLContext) c;
failed:
    eglDestroyContext(d, (EGLContext) c);
    g_error = EGL_BAD_MATCH;
    return EGL_NO_CONTEXT;
}

EGLAPI EGLSurface EGLAPIENTRY eglCreatePbufferSurface(EGLDisplay d, EGLConfig config, const EGLint* attribs) {
    (void) d;
    (void) config;
    (void) attribs;
    return (EGLSurface) 1; // the context's own window
}

EGLAPI EGLBoolean EGLAPIENTRY eglDestroySurface(EGLDisplay d, EGLSurface surface) { (void) d; (void) surface; return EGL_TRUE; }

EGLAPI EGLBoolean EGLAPIENTRY eglMakeCurrent(EGLDisplay d, EGLSurface draw, EGLSurface read, EGLContext context) {
    (void) d;
    (void) draw;
    (void) read;
    Context* c = (Context*) context;
    if (!wglMakeCurrent(c ? c->dc : NULL, c ? c->context : NULL)) return fail(EGL_BAD_CONTEXT);
    g_current = c;
    if (c) vdp_gl_resolve();
    return EGL_TRUE;
}

EGLAPI __eglMustCastToProperFunctionPointerType EGLAPIENTRY eglGetProcAddress(const char* name) {
    PROC found = wglGetProcAddress(name);
    // Some drivers answer 1, 2, 3 or -1 for the functions as old as OpenGL 1.1, which are Windows' own.
    if ((INT_PTR) found >= -1 && (INT_PTR) found <= 3) found = GetProcAddress(GetModuleHandleW(L"opengl32.dll"), name);
    return (__eglMustCastToProperFunctionPointerType) found;
}
