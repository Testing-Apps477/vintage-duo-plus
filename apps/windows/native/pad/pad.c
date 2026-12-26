#include <SDL3/SDL.h>
#include <jni.h>

// Every controller connected, of any kind SDL knows (Xbox, PlayStation, Nintendo, 8BitDo and the rest). One thread calls all of this.

#define MOST 8
#define TRIGGER (SDL_JOYSTICK_AXIS_MAX / 4)

static SDL_Gamepad* g_pads[MOST];

/** Starts looking for controllers; false when it can't. */
JNIEXPORT jboolean JNICALL Java_desktop_Pad_start(JNIEnv* env, jobject self) {
    (void) env;
    (void) self;
    // There is no window of SDL's own to have the focus.
    SDL_SetHint(SDL_HINT_JOYSTICK_ALLOW_BACKGROUND_EVENTS, "1");
    SDL_SetHint(SDL_HINT_NO_SIGNAL_HANDLERS, "1");
    if (!SDL_InitSubSystem(SDL_INIT_GAMEPAD)) return JNI_FALSE;
    SDL_SetGamepadEventsEnabled(false);
    SDL_SetJoystickEventsEnabled(false);
    return JNI_TRUE;
}

/** Lets go of them all, for another program to have. */
JNIEXPORT void JNICALL Java_desktop_Pad_stop(JNIEnv* env, jobject self) {
    (void) env;
    (void) self;
    for (int i = 0; i < MOST; i++) {
        if (g_pads[i]) SDL_CloseGamepad(g_pads[i]);
        g_pads[i] = NULL;
    }
    SDL_QuitSubSystem(SDL_INIT_GAMEPAD);
}

/** The bit in Pad.kt of a face button, by what is written on it: A is on the right of a Nintendo controller. */
static int face(SDL_Gamepad* pad, SDL_GamepadButton button) {
    switch (SDL_GetGamepadButtonLabel(pad, button)) {
        case SDL_GAMEPAD_BUTTON_LABEL_A: case SDL_GAMEPAD_BUTTON_LABEL_CROSS: return 0x1000;
        case SDL_GAMEPAD_BUTTON_LABEL_B: case SDL_GAMEPAD_BUTTON_LABEL_CIRCLE: return 0x2000;
        case SDL_GAMEPAD_BUTTON_LABEL_X: case SDL_GAMEPAD_BUTTON_LABEL_SQUARE: return 0x4000;
        case SDL_GAMEPAD_BUTTON_LABEL_Y: case SDL_GAMEPAD_BUTTON_LABEL_TRIANGLE: return 0x8000;
        default: return 0x1000 << (button - SDL_GAMEPAD_BUTTON_SOUTH);
    }
}

static const struct { SDL_GamepadButton button; int bit; } BUTTONS[] = {
    {SDL_GAMEPAD_BUTTON_DPAD_UP, 0x1}, {SDL_GAMEPAD_BUTTON_DPAD_DOWN, 0x2}, {SDL_GAMEPAD_BUTTON_DPAD_LEFT, 0x4}, {SDL_GAMEPAD_BUTTON_DPAD_RIGHT, 0x8},
    {SDL_GAMEPAD_BUTTON_START, 0x10}, {SDL_GAMEPAD_BUTTON_BACK, 0x20}, {SDL_GAMEPAD_BUTTON_LEFT_STICK, 0x40}, {SDL_GAMEPAD_BUTTON_RIGHT_STICK, 0x80},
    {SDL_GAMEPAD_BUTTON_LEFT_SHOULDER, 0x100}, {SDL_GAMEPAD_BUTTON_RIGHT_SHOULDER, 0x200},
    // 16 and 17 are the triggers.
    {SDL_GAMEPAD_BUTTON_GUIDE, 1 << 18}, {SDL_GAMEPAD_BUTTON_MISC1, 1 << 19}, {SDL_GAMEPAD_BUTTON_TOUCHPAD, 1 << 20},
    {SDL_GAMEPAD_BUTTON_RIGHT_PADDLE1, 1 << 21}, {SDL_GAMEPAD_BUTTON_LEFT_PADDLE1, 1 << 22},
    {SDL_GAMEPAD_BUTTON_RIGHT_PADDLE2, 1 << 23}, {SDL_GAMEPAD_BUTTON_LEFT_PADDLE2, 1 << 24},
};

/**
 * Fills [out] with three numbers for each controller: its id while it stays connected, its buttons (Pad.kt's bits), and its
 * sticks, 16 bits each: left x and y, right x and y (y down). Returns how many controllers there are.
 */
JNIEXPORT jint JNICALL Java_desktop_Pad_poll(JNIEnv* env, jobject self, jlongArray out) {
    (void) self;
    SDL_UpdateGamepads();
    SDL_FlushEvents(SDL_EVENT_FIRST, SDL_EVENT_LAST);
    for (int i = 0; i < MOST; i++) if (g_pads[i] && !SDL_GamepadConnected(g_pads[i])) {
        SDL_CloseGamepad(g_pads[i]);
        g_pads[i] = NULL;
    }
    int count = 0;
    SDL_JoystickID* ids = SDL_GetGamepads(&count);
    for (int n = 0; ids && n < count; n++) {
        if (SDL_GetGamepadFromID(ids[n])) continue;
        for (int i = 0; i < MOST; i++) if (!g_pads[i]) {
            g_pads[i] = SDL_OpenGamepad(ids[n]);
            break;
        }
    }
    SDL_free(ids);

    jlong found[MOST * 3];
    int pads = 0;
    for (int i = 0; i < MOST; i++) {
        SDL_Gamepad* pad = g_pads[i];
        if (!pad) continue;
        jlong pressed = 0;
        for (size_t b = 0; b < SDL_arraysize(BUTTONS); b++) if (SDL_GetGamepadButton(pad, BUTTONS[b].button)) pressed |= BUTTONS[b].bit;
        for (int b = SDL_GAMEPAD_BUTTON_SOUTH; b <= SDL_GAMEPAD_BUTTON_NORTH; b++) if (SDL_GetGamepadButton(pad, b)) pressed |= face(pad, b);
        if (SDL_GetGamepadAxis(pad, SDL_GAMEPAD_AXIS_LEFT_TRIGGER) > TRIGGER) pressed |= 1 << 16;
        if (SDL_GetGamepadAxis(pad, SDL_GAMEPAD_AXIS_RIGHT_TRIGGER) > TRIGGER) pressed |= 1 << 17;
        Uint64 sticks = 0;
        for (int a = SDL_GAMEPAD_AXIS_LEFTX; a <= SDL_GAMEPAD_AXIS_RIGHTY; a++) sticks |= (Uint64) (Uint16) SDL_GetGamepadAxis(pad, a) << (a * 16);
        found[pads * 3] = SDL_GetGamepadID(pad);
        found[pads * 3 + 1] = pressed;
        found[pads * 3 + 2] = (jlong) sticks;
        pads++;
    }
    (*env)->SetLongArrayRegion(env, out, 0, pads * 3, found);
    return pads;
}

/** "vendor|product|kind|serial number|name" of the controller with this id: kind is what its buttons are called like. */
JNIEXPORT jstring JNICALL Java_desktop_Pad_describe(JNIEnv* env, jobject self, jlong id) {
    (void) self;
    SDL_Gamepad* pad = SDL_GetGamepadFromID((SDL_JoystickID) id);
    if (!pad) return NULL;
    const char* kind = "xbox";
    switch (SDL_GetGamepadType(pad)) {
        case SDL_GAMEPAD_TYPE_PS3: case SDL_GAMEPAD_TYPE_PS4: case SDL_GAMEPAD_TYPE_PS5: kind = "playstation"; break;
        case SDL_GAMEPAD_TYPE_NINTENDO_SWITCH_PRO: case SDL_GAMEPAD_TYPE_NINTENDO_SWITCH_JOYCON_LEFT:
        case SDL_GAMEPAD_TYPE_NINTENDO_SWITCH_JOYCON_RIGHT: case SDL_GAMEPAD_TYPE_NINTENDO_SWITCH_JOYCON_PAIR: kind = "nintendo"; break;
        default: break;
    }
    const char* serial = SDL_GetGamepadSerial(pad);
    const char* name = SDL_GetGamepadName(pad);
    char text[512];
    SDL_snprintf(text, sizeof text, "%04x|%04x|%s|%s|%s", SDL_GetGamepadVendor(pad), SDL_GetGamepadProduct(pad), kind, serial ? serial : "", name ? name : "Controller");
    return (*env)->NewStringUTF(env, text);
}
