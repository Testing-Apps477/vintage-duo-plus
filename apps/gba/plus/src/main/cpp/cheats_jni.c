#include <jni.h>
#include <stdbool.h>

#include <mgba/core/cheats.h>
#include <mgba/core/core.h>

#include "cheat_codes.h"

/* The running core, from core.c; NULL when no game is loaded. */
extern struct mCore* gbaduo_active_core(void);

/* Takes every cheat out of the core, undoing any ROM patches first. */
static void clear_all(struct mCheatDevice* device) {
    while (mCheatSetsSize(&device->cheats)) {
        struct mCheatSet* set = *mCheatSetsGetPointer(&device->cheats, mCheatSetsSize(&device->cheats) - 1);
        set->enabled = false;
        mCheatRefresh(device, set); /* disabled: puts patched ROM bytes back */
        mCheatRemoveSet(device, set);
        mCheatSetDeinit(set);
    }
}

struct add_ctx {
    struct mCheatSet* set;
    bool ok;
};

static bool add_line(void* user, const char* line) {
    struct add_ctx* ctx = user;
    if (!mCheatAddLine(ctx->set, line, 0)) ctx->ok = false; /* 0: let mGBA tell the code type */
    return true;
}

/*
 * Replaces the core's cheats with [codes] (RetroArch .cht codes of the cheats that are on),
 * in the order given. Like RetroArch's mGBA core, they go into one set, so a master code
 * listed first still decrypts the codes after it. Returns, per code, whether mGBA took
 * every line of it; null when no game is loaded. Emu thread only, between frames.
 */
JNIEXPORT jbooleanArray JNICALL
Java_com_khumam_gbaduo_cheats_CheatNative_apply(JNIEnv* env, jobject thiz, jobjectArray codes) {
    struct mCore* core = gbaduo_active_core();
    if (!core || !core->cheatDevice) return NULL;
    struct mCheatDevice* device = core->cheatDevice(core);
    if (!device) return NULL;
    clear_all(device);

    jsize count = codes ? (*env)->GetArrayLength(env, codes) : 0;
    jbooleanArray results = (*env)->NewBooleanArray(env, count);
    if (!results || count == 0) return results;

    struct mCheatSet* set = device->createSet(device, NULL);
    if (!set) return results;
    bool gba = core->platform(core) == mPLATFORM_GBA;
    for (jsize i = 0; i < count; ++i) {
        jstring code = (jstring) (*env)->GetObjectArrayElement(env, codes, i);
        jboolean ok = JNI_FALSE;
        if (code) {
            const char* chars = (*env)->GetStringUTFChars(env, code, NULL);
            if (chars) {
                struct add_ctx ctx = { set, true };
                int lines = plus_cheat_split(chars, gba, add_line, &ctx);
                ok = (ctx.ok && lines > 0) ? JNI_TRUE : JNI_FALSE;
                (*env)->ReleaseStringUTFChars(env, code, chars);
            }
            (*env)->DeleteLocalRef(env, code);
        }
        (*env)->SetBooleanArrayRegion(env, results, i, 1, &ok);
    }
    mCheatAddSet(device, set);
    if (set->refresh) set->refresh(set, device);
    return results;
}
