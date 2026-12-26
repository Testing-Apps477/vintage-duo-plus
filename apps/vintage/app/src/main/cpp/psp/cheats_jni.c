#include <jni.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>

#include "cheat_codes.h"
#include "core_api.h"

/* One cheat's lines, at most this long (about 500 lines), and all of them together. */
#define MAX_CHEAT (16 * 1024)
#define MAX_ALL (512 * 1024)

/*
 * Replaces the core's cheats with [codes] (RetroArch .cht codes of the cheats that are on), in the order given. A code
 * goes in only when every line of it is a CWCheat one. Returns, per code, whether it went in; null when no game is
 * loaded. Emu thread only, between frames.
 */
JNIEXPORT jbooleanArray JNICALL
Java_com_khumam_gbaduo_cheats_CheatNative_apply(JNIEnv* env, jobject thiz, jobjectArray codes) {
    if (!gbaduo_core_loaded()) return NULL;
    jsize count = codes ? (*env)->GetArrayLength(env, codes) : 0;
    jbooleanArray results = (*env)->NewBooleanArray(env, count);
    char* all = malloc(MAX_ALL);
    if (!results || !all) {
        free(all);
        return results;
    }
    static const char HEADER[] = "_C1 cheat\n";
    size_t used = 0;
    all[0] = '\0';
    for (jsize i = 0; i < count; ++i) {
        jstring code = (jstring) (*env)->GetObjectArrayElement(env, codes, i);
        jboolean ok = JNI_FALSE;
        const char* chars = code ? (*env)->GetStringUTFChars(env, code, NULL) : NULL;
        if (chars) {
            size_t start = used + sizeof(HEADER) - 1;
            if (start + MAX_CHEAT <= MAX_ALL && plus_psp_cheat_lines(chars, all + start, MAX_CHEAT) > 0) {
                memcpy(all + used, HEADER, sizeof(HEADER) - 1);
                used = start + strlen(all + start);
                ok = JNI_TRUE;
            }
            all[used] = '\0';
            (*env)->ReleaseStringUTFChars(env, code, chars);
        }
        if (code) (*env)->DeleteLocalRef(env, code);
        (*env)->SetBooleanArrayRegion(env, results, i, 1, &ok);
    }
    gbaduo_set_cheats(all);
    free(all);
    return results;
}
