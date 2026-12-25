#include <jni.h>

#include "core_api.h"
#include "hfr.h"
#include "ocarina_fps.h"

/* The 60 fps patch's setting (hfr.h), -1 without the patch. Emu thread, or any while the game is paused. */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_n64_HfrNative_mode(JNIEnv* env, jobject thiz) {
    size_t size = 0;
    const void* ram = gbaduo_ram(&size);
    return ram ? hfr_mode(ram, size) : HFR_NONE;
}

/* Emu thread only, between frames. */
JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_n64_HfrNative_setMode(JNIEnv* env, jobject thiz, jint mode) {
    size_t size = 0;
    void* ram = gbaduo_ram(&size);
    return ram && hfr_set_mode(ram, size, mode) ? JNI_TRUE : JNI_FALSE;
}

/* The cheat for the unpatched game (ocarina_fps.h): what it draws at now, -1 for another game. Emu thread, every frame. */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_n64_HfrNative_ocarina(JNIEnv* env, jobject thiz, jint fps) {
    size_t size = 0;
    void* ram = gbaduo_can_change_code() ? gbaduo_ram(&size) : NULL;
    return ram ? ocarina_fps(ram, size, fps, gbaduo_code_changed) : OCARINA_NONE;
}
