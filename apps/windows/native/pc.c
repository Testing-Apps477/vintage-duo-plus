#include <jni.h>
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <dpapi.h>
#include <xinput.h>

static XINPUT_GAMEPAD g_pad;

typedef DWORD(WINAPI* GetState)(DWORD, XINPUT_STATE*);

#define TRIGGER 60

/** What the Xbox controller in [slot] (0 to 3) has pressed: XInput's own bits, then L2 and R2; -1 with none there. */
JNIEXPORT jint JNICALL Java_desktop_Pad_read(JNIEnv* env, jobject self, jint slot) {
    (void) env;
    (void) self;
    static GetState get;
    if (!get) {
        // Part of Windows since 8.
        HMODULE module = LoadLibraryExW(L"xinput1_4.dll", NULL, LOAD_LIBRARY_SEARCH_SYSTEM32);
        if (module) get = (GetState) (void*) GetProcAddress(module, "XInputGetState");
        if (!get) return -1;
    }
    XINPUT_STATE state;
    if (get((DWORD) slot, &state) != ERROR_SUCCESS) return -1;
    XINPUT_GAMEPAD* pad = &state.Gamepad;
    jint pressed = pad->wButtons;
    if (pad->bLeftTrigger > TRIGGER) pressed |= 1 << 16;
    if (pad->bRightTrigger > TRIGGER) pressed |= 1 << 17;
    g_pad = *pad;
    return pressed;
}

/** The sticks as [read] last found them, 16 bits each: left x and y, right x and y. */
JNIEXPORT jlong JNICALL Java_desktop_Pad_sticks(JNIEnv* env, jobject self) {
    (void) env;
    (void) self;
    return (jlong) ((UINT64) (USHORT) g_pad.sThumbLX | (UINT64) (USHORT) g_pad.sThumbLY << 16 |
                    (UINT64) (USHORT) g_pad.sThumbRX << 32 | (UINT64) (USHORT) g_pad.sThumbRY << 48);
}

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
