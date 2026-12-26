#include <jni.h>
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <dpapi.h>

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
