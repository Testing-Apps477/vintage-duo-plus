#include <jni.h>
#include <stdbool.h>
#include <string.h>

#include "cheat_codes.h"
#include "core_api.h"

/* A code's lines joined, at most this long (no PlayStation cheat comes near it). */
#define MAX_CODE 255

struct join_ctx {
    char text[MAX_CODE + 1];
    size_t length;
    bool ok;
};

/*
 * Each line of a code, checked, joined with '+': PCSX ReARMed's libretro cheat call turns the separators
 * back into ' ' and '\n' in turn, so "XXXXXXXX YYYY+XXXXXXXX YYYY" is two lines again.
 */
static bool add_line(void* user, const char* line) {
    struct join_ctx* ctx = user;
    if (!plus_psx_cheat_valid(line)) ctx->ok = false;
    size_t n = strlen(line);
    size_t need = n + (ctx->length ? 1 : 0);
    if (ctx->length + need > MAX_CODE) {
        ctx->ok = false;
        return false;
    }
    if (ctx->length) ctx->text[ctx->length++] = '+';
    memcpy(ctx->text + ctx->length, line, n);
    ctx->length += n;
    ctx->text[ctx->length] = '\0';
    return true;
}

/* Turns off the cheat at [index] of the ones that went in, putting back what it had overwritten. Emu thread only, between frames. */
JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_cheats_CheatNative_undo(JNIEnv* env, jobject thiz, jint index) {
    if (index >= 0) gbaduo_cheat_undo((unsigned) index);
}

/*
 * Replaces the core's cheats with [codes] (RetroArch .cht codes of the cheats that are on),
 * in the order given. A code goes in only when PCSX ReARMed can read every line of it. Returns,
 * per code, whether it went in; null when no game is loaded. Emu thread only, between frames.
 */
JNIEXPORT jbooleanArray JNICALL
Java_com_khumam_gbaduo_cheats_CheatNative_apply(JNIEnv* env, jobject thiz, jobjectArray codes) {
    if (!gbaduo_core_loaded()) return NULL;
    gbaduo_cheats_reset();

    jsize count = codes ? (*env)->GetArrayLength(env, codes) : 0;
    jbooleanArray results = (*env)->NewBooleanArray(env, count);
    if (!results || count == 0) return results;

    unsigned index = 0;
    for (jsize i = 0; i < count; ++i) {
        jstring code = (jstring) (*env)->GetObjectArrayElement(env, codes, i);
        jboolean ok = JNI_FALSE;
        if (code) {
            const char* chars = (*env)->GetStringUTFChars(env, code, NULL);
            if (chars) {
                struct join_ctx ctx = { .length = 0, .ok = true };
                ctx.text[0] = '\0';
                int lines = plus_cheat_split(chars, true, add_line, &ctx);
                if (ctx.ok && lines > 0) {
                    gbaduo_cheat_set(index++, true, ctx.text);
                    ok = JNI_TRUE;
                }
                (*env)->ReleaseStringUTFChars(env, code, chars);
            }
            (*env)->DeleteLocalRef(env, code);
        }
        (*env)->SetBooleanArrayRegion(env, results, i, 1, &ok);
    }
    return results;
}
