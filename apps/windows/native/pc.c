#include <jni.h>
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <dpapi.h>
#include <dwmapi.h>
#include <stdlib.h>
#include <wchar.h>

/** [data] sealed for this Windows account, or opened again; null when Windows can't. */
JNIEXPORT jbyteArray JNICALL Java_desktop_Secrets_protect(JNIEnv* env, jobject self, jbyteArray data, jboolean seal) {
    (void) self;
    jsize length = (*env)->GetArrayLength(env, data);
    jbyte* bytes = (*env)->GetByteArrayElements(env, data, NULL);
    if (!bytes) return NULL;
    DATA_BLOB in = {(DWORD) length, (BYTE*) bytes}, out = {0};
    BOOL ok = seal ? CryptProtectData(&in, NULL, NULL, NULL, NULL, CRYPTPROTECT_UI_FORBIDDEN, &out)
                   : CryptUnprotectData(&in, NULL, NULL, NULL, NULL, CRYPTPROTECT_UI_FORBIDDEN, &out);
    (*env)->ReleaseByteArrayElements(env, data, bytes, JNI_ABORT);
    if (!ok) return NULL;
    jbyteArray result = (*env)->NewByteArray(env, (jsize) out.cbData);
    if (result) (*env)->SetByteArrayRegion(env, result, 0, (jsize) out.cbData, (const jbyte*) out.pbData);
    SecureZeroMemory(out.pbData, out.cbData);
    LocalFree(out.pbData);
    return result;
}

/** Not in every mingw's headers: PROCESS_POWER_THROTTLING_STATE, its class and its two switches, and the timer's flag. */
struct Throttling { ULONG version, control, state; };
#define POWER_THROTTLING 4
#define EXECUTION_SPEED 1
#define IGNORE_TIMER_RESOLUTION 4
#ifndef CREATE_WAITABLE_TIMER_HIGH_RESOLUTION
#define CREATE_WAITABLE_TIMER_HIGH_RESOLUTION 2
#endif

/**
 * Windows 11 makes the timers of a process coarse (to 15 ms) while its window is covered, as an overlay or a frame
 * generator over the game does, and may run it slower. Not this one. Older versions of Windows just say no.
 */
JNIEXPORT void JNICALL Java_desktop_Clock_keepPace(JNIEnv* env, jobject self) {
    (void) env;
    (void) self;
    typedef BOOL (WINAPI *Set)(HANDLE, int, void*, DWORD);
    Set set = (Set) (void*) GetProcAddress(GetModuleHandleW(L"kernel32.dll"), "SetProcessInformation");
    if (!set) return;
    struct Throttling both = {1, EXECUTION_SPEED | IGNORE_TIMER_RESOLUTION, 0}, speed = {1, EXECUTION_SPEED, 0};
    if (!set(GetCurrentProcess(), POWER_THROTTLING, &both, sizeof both)) set(GetCurrentProcess(), POWER_THROTTLING, &speed, sizeof speed);
}

/** Sleeps for [nanos], to about half a millisecond; false when this Windows has no such timer. One thread only. */
JNIEXPORT jboolean JNICALL Java_desktop_Clock_rest(JNIEnv* env, jobject self, jlong nanos) {
    (void) env;
    (void) self;
    static HANDLE timer;
    static BOOL tried;
    if (!tried) {
        tried = TRUE;
        timer = CreateWaitableTimerExW(NULL, NULL, CREATE_WAITABLE_TIMER_HIGH_RESOLUTION, TIMER_ALL_ACCESS);
    }
    LARGE_INTEGER due = {.QuadPart = -(nanos / 100)};
    return timer && SetWaitableTimer(timer, &due, 0, NULL, NULL, FALSE) && WaitForSingleObject(timer, INFINITE) == WAIT_OBJECT_0;
}

/** The screen's refreshes, as Windows puts the desktop together: [answer] gets one's length and how long ago one started, in ns. */
JNIEXPORT jboolean JNICALL Java_desktop_Clock_screen(JNIEnv* env, jobject self, jlongArray answer) {
    (void) self;
    DWM_TIMING_INFO info = {.cbSize = sizeof info};
    LARGE_INTEGER now, second;
    if (FAILED(DwmGetCompositionTimingInfo(NULL, &info)) || !QueryPerformanceCounter(&now) || !QueryPerformanceFrequency(&second)) return JNI_FALSE;
    if (!info.rateRefresh.uiNumerator || !info.rateRefresh.uiDenominator || !info.qpcVBlank) return JNI_FALSE;
    jlong result[2] = {
        (jlong) (1e9 * info.rateRefresh.uiDenominator / info.rateRefresh.uiNumerator),
        (jlong) (1e9 * (double) (now.QuadPart - (LONGLONG) info.qpcVBlank) / (double) second.QuadPart),
    };
    (*env)->SetLongArrayRegion(env, answer, 0, 2, result);
    return JNI_TRUE;
}

#define BEFORE L"VintageDuoPlacement"

/**
 * Lets [handle]'s window cover its whole screen without a frame, or puts it back as it was. Java's own full screen takes
 * the screen for itself, which can take the graphics card away from the picture, and keeps the frame.
 */
JNIEXPORT jboolean JNICALL Java_desktop_WholeScreen_cover(JNIEnv* env, jobject self, jlong handle, jboolean on) {
    (void) env;
    (void) self;
    HWND window = (HWND) (INT_PTR) handle;
    LONG_PTR style = GetWindowLongPtrW(window, GWL_STYLE);
    WINDOWPLACEMENT* before = GetPropW(window, BEFORE);
    if (on) {
        MONITORINFO screen = {.cbSize = sizeof screen};
        if (!GetMonitorInfoW(MonitorFromWindow(window, MONITOR_DEFAULTTONEAREST), &screen)) return JNI_FALSE;
        if (!before) {
            before = HeapAlloc(GetProcessHeap(), HEAP_ZERO_MEMORY, sizeof *before);
            if (!before) return JNI_FALSE;
            before->length = sizeof *before;
            if (!GetWindowPlacement(window, before) || !SetPropW(window, BEFORE, before)) {
                HeapFree(GetProcessHeap(), 0, before);
                return JNI_FALSE;
            }
        }
        RECT r = screen.rcMonitor;
        SetWindowLongPtrW(window, GWL_STYLE, style & ~(LONG_PTR) WS_OVERLAPPEDWINDOW);
        return SetWindowPos(window, HWND_TOP, r.left, r.top, r.right - r.left, r.bottom - r.top, SWP_NOOWNERZORDER | SWP_FRAMECHANGED) != 0;
    }
    if (!before) return JNI_TRUE;
    RemovePropW(window, BEFORE);
    SetWindowLongPtrW(window, GWL_STYLE, style | WS_OVERLAPPEDWINDOW);
    SetWindowPlacement(window, before);
    HeapFree(GetProcessHeap(), 0, before);
    return SetWindowPos(window, NULL, 0, 0, 0, 0, SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_NOOWNERZORDER | SWP_FRAMECHANGED) != 0;
}

/** A Java text as Windows wants it, to be freed; NULL when there is none. */
static WCHAR* wide(JNIEnv* env, jstring text) {
    if (!text) return NULL;
    jsize length = (*env)->GetStringLength(env, text);
    WCHAR* copy = calloc((size_t) length + 1, sizeof(WCHAR));
    if (copy) (*env)->GetStringRegion(env, text, 0, length, (jchar*) copy);
    return copy;
}

/** The text [name] in this user's [key] of the registry; null when it isn't there. */
JNIEXPORT jstring JNICALL Java_desktop_AutoHdr_get(JNIEnv* env, jobject self, jstring key, jstring name) {
    (void) self;
    WCHAR *k = wide(env, key), *n = wide(env, name), text[2048];
    DWORD size = sizeof text;
    BOOL found = k && n && RegGetValueW(HKEY_CURRENT_USER, k, n, RRF_RT_REG_SZ, NULL, text, &size) == ERROR_SUCCESS;
    free(k);
    free(n);
    return found ? (*env)->NewString(env, (const jchar*) text, (jsize) wcslen(text)) : NULL;
}

/** Puts [value] there, or takes away what is there when it is null. */
JNIEXPORT jboolean JNICALL Java_desktop_AutoHdr_put(JNIEnv* env, jobject self, jstring key, jstring name, jstring value) {
    (void) self;
    WCHAR *k = wide(env, key), *n = wide(env, name), *v = wide(env, value);
    LSTATUS done = ERROR_OUTOFMEMORY;
    if (k && n && (v || !value)) done = v
        ? RegSetKeyValueW(HKEY_CURRENT_USER, k, n, REG_SZ, v, (DWORD) ((wcslen(v) + 1) * sizeof(WCHAR)))
        : RegDeleteKeyValueW(HKEY_CURRENT_USER, k, n);
    free(k);
    free(n);
    free(v);
    return done == ERROR_SUCCESS || (!value && done == ERROR_FILE_NOT_FOUND);
}
