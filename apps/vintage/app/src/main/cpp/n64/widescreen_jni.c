#include <jni.h>

#include "core_api.h"
#include "widescreen.h"

/* The running game's codes: an address and a value for each line (widescreen.h). Emu thread. */
JNIEXPORT jboolean JNICALL
Java_com_khumam_gbaduo_n64_WidescreenNative_set(JNIEnv* env, jobject thiz, jintArray lines) {
    jsize count = (*env)->GetArrayLength(env, lines);
    jint* values = (*env)->GetIntArrayElements(env, lines, NULL);
    if (!values) return JNI_FALSE;
    bool ok = gbaduo_can_change_code() && widescreen_set((const uint32_t*) values, (size_t) count / 2);
    (*env)->ReleaseIntArrayElements(env, lines, values, JNI_ABORT);
    return ok ? JNI_TRUE : JNI_FALSE;
}

/* Emu thread, before every frame. */
JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_n64_WidescreenNative_flat(JNIEnv* env, jobject thiz, jboolean narrow) {
    gbaduo_wide_2d(narrow);
}

/* The same. */
JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_n64_WidescreenNative_service(JNIEnv* env, jobject thiz, jboolean on) {
    size_t size = 0;
    void* ram = gbaduo_can_change_code() ? gbaduo_ram(&size) : NULL;
    if (ram) widescreen_service(ram, size, on && !gbaduo_starting(), gbaduo_code_changed);
}
