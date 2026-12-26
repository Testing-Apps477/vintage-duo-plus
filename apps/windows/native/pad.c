#include <jni.h>
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <xinput.h>

typedef DWORD(WINAPI* GetState)(DWORD, XINPUT_STATE*);

#define TRIGGER 60
#define STICK 14000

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
    // The left stick is the D-pad too.
    if (pad->sThumbLY > STICK) pressed |= XINPUT_GAMEPAD_DPAD_UP;
    if (pad->sThumbLY < -STICK) pressed |= XINPUT_GAMEPAD_DPAD_DOWN;
    if (pad->sThumbLX < -STICK) pressed |= XINPUT_GAMEPAD_DPAD_LEFT;
    if (pad->sThumbLX > STICK) pressed |= XINPUT_GAMEPAD_DPAD_RIGHT;
    return pressed;
}
