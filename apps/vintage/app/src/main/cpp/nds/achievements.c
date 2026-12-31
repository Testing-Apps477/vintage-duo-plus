// RetroAchievements: the rcheevos rc_client, bridged to Kotlin
// (com.khumam.gbaduo.achievements.RaNative / RetroAchievements).
//
// One rc_client lives for the whole app so the login survives between games.
// rcheevos makes no network calls: server_call hands each request to Kotlin, which
// answers through RaNative.serverResponse(handle, ...). Memory reads go through the
// loaded DS core (bus.h), so doFrame/loadGame must run on the emulator thread.
//
// Softcore only for now: the server demotes hardcore unlocks until RetroAchievements
// has validated GBADuo's User-Agent, and hardcore would also have to block loading states.

#include <jni.h>
#include <stdlib.h>
#include <stdio.h>
#include <stdarg.h>
#include <string.h>
#include <android/log.h>

#include "bus.h"
#include "core_api.h"

#include <rc_client.h>
#include <rc_consoles.h>
#include <rc_error.h>
#include <rc_hash.h>
#include <unistd.h>

#define LOG_TAG "GBADuoRA"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)


static JavaVM* g_vm;
static jclass g_bridge;               // RetroAchievements (callbacks)
static jmethodID g_serverCall;        // (JLjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V
static jmethodID g_onLogin;           // (ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;I)V
static jmethodID g_onGameLoad;        // (ILjava/lang/String;Ljava/lang/String;IIILjava/lang/String;)V
static jmethodID g_onEvent;           // (ILjava/lang/String;Ljava/lang/String;ILjava/lang/String;)V
static jmethodID g_onIndicator;       // (IILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V
static jmethodID g_onSetCompleted;    // (ZLjava/lang/String;Ljava/lang/String;Ljava/lang/String;IIZ)V

static rc_client_t* g_client;
static uint32_t g_console;            // console id of the loaded game, for memory mapping

// Event types passed to RetroAchievements.onEvent (keep in sync with RetroAchievements.kt).
enum {
    EVENT_ACHIEVEMENT = 1,
    EVENT_GAME_COMPLETED = 2,
    EVENT_SERVER_ERROR = 3,
    EVENT_DISCONNECTED = 4,
    EVENT_RECONNECTED = 5,
    // Corner indicators, passed to RetroAchievements.onIndicator.
    INDICATOR_CHALLENGE_SHOW = 1,
    INDICATOR_CHALLENGE_HIDE = 2,
    INDICATOR_PROGRESS_SHOW = 3,
    INDICATOR_PROGRESS_HIDE = 4,
};

// ---- JNI plumbing ---------------------------------------------------------------

static JNIEnv* env_for_thread(void) {
    JNIEnv* env = NULL;
    if (!g_vm) {
        return NULL;
    }
    if ((*g_vm)->GetEnv(g_vm, (void**) &env, JNI_VERSION_1_6) == JNI_EDETACHED) {
        // rc_client calls back on whichever thread delivered the server response; those are
        // Java threads, but be safe for native ones too.
        if ((*g_vm)->AttachCurrentThread(g_vm, &env, NULL) != JNI_OK) {
            return NULL;
        }
    }
    return env;
}

static jstring jstr(JNIEnv* env, const char* s) {
    return s ? (*env)->NewStringUTF(env, s) : NULL;
}

static void clear_exception(JNIEnv* env) {
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
    }
}

// ---- rc_client callbacks ---------------------------------------------------------

/** RA addresses -> bus addresses (bus.h), using rcheevos' own memory map for the DS. */
static uint32_t read_memory(uint32_t address, uint8_t* buffer, uint32_t num_bytes, rc_client_t* client) {
    (void) client;
    const rc_memory_regions_t* regions = rc_console_memory_regions(g_console);
    if (!gbaduo_core_loaded() || !regions) {
        return 0;
    }
    for (uint32_t i = 0; i < num_bytes; i++) {
        uint32_t ra = address + i;
        uint32_t j;
        for (j = 0; j < regions->num_regions; j++) {
            const rc_memory_region_t* r = &regions->region[j];
            if (ra >= r->start_address && ra <= r->end_address) {
                buffer[i] = gbaduo_bus_read8(r->real_address + (ra - r->start_address));
                break;
            }
        }
        if (j == regions->num_regions) {
            return i; // unmapped: stop, rcheevos treats the rest as unavailable
        }
    }
    return num_bytes;
}

struct PendingCall {
    rc_client_server_callback_t callback;
    void* callback_data;
};

static void server_call(const rc_api_request_t* request, rc_client_server_callback_t callback,
                        void* callback_data, rc_client_t* client) {
    (void) client;
    JNIEnv* env = env_for_thread();
    struct PendingCall* call = malloc(sizeof(*call));
    if (!env || !call) {
        free(call);
        rc_api_server_response_t none = {0};
        none.http_status_code = RC_API_SERVER_RESPONSE_CLIENT_ERROR;
        callback(&none, callback_data);
        return;
    }
    call->callback = callback;
    call->callback_data = callback_data;
    jstring url = jstr(env, request->url);
    jstring post = jstr(env, request->post_data);
    jstring type = jstr(env, request->content_type);
    (*env)->CallStaticVoidMethod(env, g_bridge, g_serverCall, (jlong) (intptr_t) call, url, post, type);
    clear_exception(env);
    (*env)->DeleteLocalRef(env, url);
    if (post) (*env)->DeleteLocalRef(env, post);
    if (type) (*env)->DeleteLocalRef(env, type);
}

static void log_message(const char* message, const rc_client_t* client) {
    (void) client;
    LOGI("%s", message);
}

static void login_callback(int result, const char* error_message, rc_client_t* client, void* userdata) {
    (void) userdata;
    JNIEnv* env = env_for_thread();
    if (!env) {
        return;
    }
    const rc_client_user_t* user = result == RC_OK ? rc_client_get_user_info(client) : NULL;
    jstring err = jstr(env, error_message);
    jstring username = jstr(env, user ? user->username : NULL);
    jstring display = jstr(env, user ? user->display_name : NULL);
    jstring token = jstr(env, user ? user->token : NULL);
    (*env)->CallStaticVoidMethod(env, g_bridge, g_onLogin, (jint) result, err, username, display, token,
                                 (jint) (user ? user->score : 0));
    clear_exception(env);
}

static void load_game_callback(int result, const char* error_message, rc_client_t* client, void* userdata) {
    (void) userdata;
    JNIEnv* env = env_for_thread();
    if (!env) {
        return;
    }
    const rc_client_game_t* game = result == RC_OK ? rc_client_get_game_info(client) : NULL;
    rc_client_user_game_summary_t summary;
    memset(&summary, 0, sizeof(summary));
    char image[256] = {0};
    if (game) {
        rc_client_get_user_game_summary(client, &summary);
        rc_client_game_get_image_url(game, image, sizeof(image));
    }
    jstring err = jstr(env, error_message);
    jstring title = jstr(env, game ? game->title : NULL);
    jstring imageUrl = jstr(env, image[0] ? image : NULL);
    (*env)->CallStaticVoidMethod(env, g_bridge, g_onGameLoad, (jint) result, err, title,
                                 (jint) (game ? game->id : 0),
                                 (jint) summary.num_core_achievements,
                                 (jint) summary.num_unlocked_achievements, imageUrl);
    clear_exception(env);
}

static void send_event(int type, const char* title, const char* description, uint32_t points, const char* badgeUrl) {
    JNIEnv* env = env_for_thread();
    if (!env) {
        return;
    }
    jstring t = jstr(env, title);
    jstring d = jstr(env, description);
    jstring b = jstr(env, badgeUrl);
    (*env)->CallStaticVoidMethod(env, g_bridge, g_onEvent, (jint) type, t, d, (jint) points, b);
    clear_exception(env);
    if (t) (*env)->DeleteLocalRef(env, t);
    if (d) (*env)->DeleteLocalRef(env, d);
    if (b) (*env)->DeleteLocalRef(env, b);
}

/** A challenge or progress indicator for the game screen's corner. [achievement] may be NULL on hide. */
static void send_indicator(int type, const rc_client_achievement_t* achievement) {
    JNIEnv* env = env_for_thread();
    if (!env || !g_onIndicator) {
        return;
    }
    char badge[256] = {0};
    if (achievement) {
        rc_client_achievement_get_image_url(achievement, RC_CLIENT_ACHIEVEMENT_STATE_UNLOCKED, badge, sizeof(badge));
    }
    jstring t = jstr(env, achievement ? achievement->title : NULL);
    jstring p = jstr(env, achievement && achievement->measured_progress[0] ? achievement->measured_progress : NULL);
    jstring b = jstr(env, badge[0] ? badge : NULL);
    (*env)->CallStaticVoidMethod(env, g_bridge, g_onIndicator, (jint) type,
                                 (jint) (achievement ? achievement->id : 0), t, p, b);
    clear_exception(env);
    if (t) (*env)->DeleteLocalRef(env, t);
    if (p) (*env)->DeleteLocalRef(env, p);
    if (b) (*env)->DeleteLocalRef(env, b);
}

/** The main set or a subset was finished: the big popup, with the set's totals. */
static void send_set_completed(rc_client_t* client, const rc_client_subset_t* subset, int is_subset) {
    const rc_client_game_t* game = rc_client_get_game_info(client);
    JNIEnv* env = env_for_thread();
    if (!env || !g_onSetCompleted) {
        if (!is_subset) send_event(EVENT_GAME_COMPLETED, game ? game->title : NULL, NULL, 0, NULL);
        return;
    }
    rc_client_user_game_summary_t summary;
    memset(&summary, 0, sizeof(summary));
    if (subset) rc_client_get_user_subset_summary(client, subset->id, &summary);
    else rc_client_get_user_game_summary(client, &summary);
    char image[256] = {0};
    if (is_subset && subset && subset->badge_url) {
        snprintf(image, sizeof(image), "%s", subset->badge_url);
    } else if (game) {
        rc_client_game_get_image_url(game, image, sizeof(image));
    }
    jstring g = jstr(env, game ? game->title : NULL);
    jstring t = jstr(env, subset ? subset->title : NULL);
    jstring i = jstr(env, image[0] ? image : NULL);
    (*env)->CallStaticVoidMethod(env, g_bridge, g_onSetCompleted, (jboolean) (is_subset ? JNI_TRUE : JNI_FALSE), g, t, i,
                                 (jint) summary.num_core_achievements, (jint) summary.points_core,
                                 (jboolean) (rc_client_get_hardcore_enabled(client) ? JNI_TRUE : JNI_FALSE));
    clear_exception(env);
    if (g) (*env)->DeleteLocalRef(env, g);
    if (t) (*env)->DeleteLocalRef(env, t);
    if (i) (*env)->DeleteLocalRef(env, i);
}

static void event_handler(const rc_client_event_t* event, rc_client_t* client) {
    switch (event->type) {
    case RC_CLIENT_EVENT_ACHIEVEMENT_TRIGGERED: {
        char badge[256] = {0};
        rc_client_achievement_get_image_url(event->achievement, RC_CLIENT_ACHIEVEMENT_STATE_UNLOCKED, badge, sizeof(badge));
        send_event(EVENT_ACHIEVEMENT, event->achievement->title, event->achievement->description,
                   event->achievement->points, badge[0] ? badge : NULL);
        break;
    }
    case RC_CLIENT_EVENT_GAME_COMPLETED:
        send_set_completed(client, event->subset, 0);
        break;
    case RC_CLIENT_EVENT_SUBSET_COMPLETED:
        send_set_completed(client, event->subset, 1);
        break;
    case RC_CLIENT_EVENT_SERVER_ERROR:
        send_event(EVENT_SERVER_ERROR, event->server_error ? event->server_error->api : NULL,
                   event->server_error ? event->server_error->error_message : NULL, 0, NULL);
        break;
    case RC_CLIENT_EVENT_DISCONNECTED:
        send_event(EVENT_DISCONNECTED, NULL, NULL, 0, NULL);
        break;
    case RC_CLIENT_EVENT_RECONNECTED:
        send_event(EVENT_RECONNECTED, NULL, NULL, 0, NULL);
        break;
    case RC_CLIENT_EVENT_ACHIEVEMENT_CHALLENGE_INDICATOR_SHOW:
        send_indicator(INDICATOR_CHALLENGE_SHOW, event->achievement);
        break;
    case RC_CLIENT_EVENT_ACHIEVEMENT_CHALLENGE_INDICATOR_HIDE:
        send_indicator(INDICATOR_CHALLENGE_HIDE, event->achievement);
        break;
    case RC_CLIENT_EVENT_ACHIEVEMENT_PROGRESS_INDICATOR_SHOW:
    case RC_CLIENT_EVENT_ACHIEVEMENT_PROGRESS_INDICATOR_UPDATE:
        send_indicator(INDICATOR_PROGRESS_SHOW, event->achievement);
        break;
    case RC_CLIENT_EVENT_ACHIEVEMENT_PROGRESS_INDICATOR_HIDE:
        send_indicator(INDICATOR_PROGRESS_HIDE, NULL);
        break;
    default:
        // Leaderboards aren't shown yet.
        break;
    }
}

// ---- RaNative ------------------------------------------------------------------------

#define RA_NATIVE(name) Java_com_khumam_gbaduo_achievements_RaNative_##name

JNIEXPORT jboolean JNICALL
RA_NATIVE(init)(JNIEnv* env, jobject thiz) {
    if (g_client) {
        return JNI_TRUE;
    }
    (*env)->GetJavaVM(env, &g_vm);
    jclass bridge = (*env)->FindClass(env, "com/khumam/gbaduo/achievements/RetroAchievements");
    if (!bridge) {
        clear_exception(env);
        return JNI_FALSE;
    }
    g_bridge = (*env)->NewGlobalRef(env, bridge);
    g_serverCall = (*env)->GetStaticMethodID(env, g_bridge, "serverCall",
        "(JLjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V");
    g_onLogin = (*env)->GetStaticMethodID(env, g_bridge, "onLogin",
        "(ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;I)V");
    g_onGameLoad = (*env)->GetStaticMethodID(env, g_bridge, "onGameLoad",
        "(ILjava/lang/String;Ljava/lang/String;IIILjava/lang/String;)V");
    g_onEvent = (*env)->GetStaticMethodID(env, g_bridge, "onEvent",
        "(ILjava/lang/String;Ljava/lang/String;ILjava/lang/String;)V");
    // Optional: without it the corner indicators just stay off.
    g_onIndicator = (*env)->GetStaticMethodID(env, g_bridge, "onIndicator",
        "(IILjava/lang/String;Ljava/lang/String;Ljava/lang/String;)V");
    if (!g_onIndicator) {
        clear_exception(env);
    }
    // Optional too: without it a finished main set falls back to the plain popup.
    g_onSetCompleted = (*env)->GetStaticMethodID(env, g_bridge, "onSetCompleted",
        "(ZLjava/lang/String;Ljava/lang/String;Ljava/lang/String;IIZ)V");
    if (!g_onSetCompleted) {
        clear_exception(env);
    }
    if (!g_serverCall || !g_onLogin || !g_onGameLoad || !g_onEvent) {
        clear_exception(env);
        LOGE("RetroAchievements callbacks missing");
        return JNI_FALSE;
    }

    g_client = rc_client_create(read_memory, server_call);
    if (!g_client) {
        return JNI_FALSE;
    }
    rc_client_enable_logging(g_client, RC_CLIENT_LOG_LEVEL_INFO, log_message);
    rc_client_set_event_handler(g_client, event_handler);
    rc_client_set_hardcore_enabled(g_client, 0);
    rc_client_set_allow_background_memory_reads(g_client, 0);
    return JNI_TRUE;
}

/** "rcheevos/12.5" for the User-Agent header. */
JNIEXPORT jstring JNICALL
RA_NATIVE(userAgentClause)(JNIEnv* env, jobject thiz) {
    char clause[64] = {0};
    if (g_client) {
        rc_client_get_user_agent_clause(g_client, clause, sizeof(clause));
    }
    return (*env)->NewStringUTF(env, clause);
}

JNIEXPORT void JNICALL
RA_NATIVE(loginWithPassword)(JNIEnv* env, jobject thiz, jstring username, jstring password) {
    if (!g_client) return;
    const char* u = (*env)->GetStringUTFChars(env, username, NULL);
    const char* p = (*env)->GetStringUTFChars(env, password, NULL);
    rc_client_begin_login_with_password(g_client, u, p, login_callback, NULL);
    (*env)->ReleaseStringUTFChars(env, username, u);
    (*env)->ReleaseStringUTFChars(env, password, p);
}

JNIEXPORT void JNICALL
RA_NATIVE(loginWithToken)(JNIEnv* env, jobject thiz, jstring username, jstring token) {
    if (!g_client) return;
    const char* u = (*env)->GetStringUTFChars(env, username, NULL);
    const char* t = (*env)->GetStringUTFChars(env, token, NULL);
    rc_client_begin_login_with_token(g_client, u, t, login_callback, NULL);
    (*env)->ReleaseStringUTFChars(env, username, u);
    (*env)->ReleaseStringUTFChars(env, token, t);
}

JNIEXPORT void JNICALL
RA_NATIVE(logout)(JNIEnv* env, jobject thiz) {
    if (g_client) rc_client_logout(g_client);
}

/*
 * The hasher's file reader. A ROM from the library is open as a document descriptor and named
 * "/proc/self/fd/N"; Android's storage refuses to open that name again, so the hasher reads a duplicate of
 * the descriptor instead (from the start; the core reads the ROM by position, so the shared offset is free).
 */
static void* hash_open(const char* path) {
    static const char prefix[] = "/proc/self/fd/";
    if (strncmp(path, prefix, sizeof(prefix) - 1) == 0) {
        int fd = dup(atoi(path + sizeof(prefix) - 1));
        if (fd < 0) return NULL;
        FILE* file = fdopen(fd, "rb");
        if (!file) { close(fd); return NULL; }
        fseeko(file, 0, SEEK_SET);
        return file;
    }
    return fopen(path, "rb");
}
static void hash_seek(void* file, int64_t offset, int origin) { fseeko((FILE*) file, (off_t) offset, origin); }
static int64_t hash_tell(void* file) { return (int64_t) ftello((FILE*) file); }
static size_t hash_read(void* file, void* buffer, size_t bytes) { return fread(buffer, 1, bytes, (FILE*) file); }
static void hash_close(void* file) { fclose((FILE*) file); }

/** Identifies the loaded ROM by its RetroAchievements hash and starts a session. Emu thread. */
JNIEXPORT jboolean JNICALL
RA_NATIVE(loadGame)(JNIEnv* env, jobject thiz) {
    const char* path = gbaduo_game_path();
    if (!g_client || !gbaduo_core_loaded() || !path) {
        return JNI_FALSE;
    }
    g_console = RC_CONSOLE_NINTENDO_DS;
    static struct rc_hash_filereader reader = { hash_open, hash_seek, hash_tell, hash_read, hash_close };
    rc_hash_init_custom_filereader(&reader);
    // The ROM is hashed from its file, the way RetroAchievements hashes DS games (header, ARM9/ARM7 code, icon).
    rc_client_begin_identify_and_load_game(g_client, g_console, path, NULL, 0, load_game_callback, NULL);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
RA_NATIVE(unloadGame)(JNIEnv* env, jobject thiz) {
    if (g_client) rc_client_unload_game(g_client);
    g_console = 0;
}

/** After each emulated frame, on the emu thread. */
JNIEXPORT void JNICALL
RA_NATIVE(doFrame)(JNIEnv* env, jobject thiz) {
    if (g_client) rc_client_do_frame(g_client);
}

/** While paused (keeps the session alive, retries queued unlocks). */
JNIEXPORT void JNICALL
RA_NATIVE(idle)(JNIEnv* env, jobject thiz) {
    if (g_client) rc_client_idle(g_client);
}

/** Kotlin's answer to serverCall: [body] null means the request failed or timed out. */
JNIEXPORT void JNICALL
RA_NATIVE(serverResponse)(JNIEnv* env, jobject thiz, jlong handle, jbyteArray body, jint status) {
    struct PendingCall* call = (struct PendingCall*) (intptr_t) handle;
    if (!call) {
        return;
    }
    rc_api_server_response_t response;
    memset(&response, 0, sizeof(response));
    jbyte* bytes = NULL;
    if (body) {
        bytes = (*env)->GetByteArrayElements(env, body, NULL);
        response.body = (const char*) bytes;
        response.body_length = (size_t) (*env)->GetArrayLength(env, body);
    }
    response.http_status_code = status;
    call->callback(&response, call->callback_data);
    if (bytes) {
        (*env)->ReleaseByteArrayElements(env, body, bytes, JNI_ABORT);
    }
    free(call);
}

/* Plus additions: achievement list and save-state progress on the official client. */
typedef struct Json { char* text; size_t length, capacity; } Json;
static void append(Json* j, const char* format, ...) {
    va_list a, copy; va_start(a, format); va_copy(copy, a);
    int n = vsnprintf(NULL, 0, format, copy); va_end(copy);
    if (n < 0) { va_end(a); return; }
    size_t need = j->length + (size_t)n + 1;
    if (need > j->capacity) { j->capacity = need * 2; j->text = realloc(j->text, j->capacity); }
    if (!j->text) abort();
    vsnprintf(j->text + j->length, j->capacity - j->length, format, a);
    va_end(a); j->length += (size_t)n;
}
static void string(Json* j, const char* value) {
    append(j, "\"");
    for (const unsigned char* p=(const unsigned char*)(value ? value : ""); *p; p++) {
        if (*p=='"' || *p=='\\') append(j, "\\%c", *p);
        else if (*p<32) append(j, "\\u%04x", *p);
        else append(j, "%c", *p);
    }
    append(j, "\"");
}
static jbyteArray bytes(JNIEnv* env, const void* data, size_t size) {
    jbyteArray result = (*env)->NewByteArray(env, (jsize)size);
    if (result && size) (*env)->SetByteArrayRegion(env, result, 0, (jsize)size, data);
    return result;
}
static jbyteArray json_result(JNIEnv* env, Json* j) {
    jbyteArray result=bytes(env, j->text, j->length); free(j->text); return result;
}
/**
 * The game, its sets (main set first, then subsets) with totals, and every achievement tagged with
 * its set, for the quick menu's achievements page. See RetroAchievements.parseSets.
 */
JNIEXPORT jbyteArray JNICALL RA_NATIVE(achievementList)(JNIEnv* env,jobject self){
    (void)self;Json j={0};
    const rc_client_game_t* game=g_client?rc_client_get_game_info(g_client):NULL;
    char image[256]={0};if(game)rc_client_game_get_image_url(game,image,sizeof(image));
    append(&j,"{\"game\":");string(&j,game?game->title:NULL);append(&j,",\"image\":");string(&j,image);
    append(&j,",\"hardcore\":%s,\"sets\":[",g_client&&rc_client_get_hardcore_enabled(g_client)?"true":"false");
    uint32_t first=0;
    rc_client_subset_list_t* subsets=game?rc_client_create_subset_list(g_client):NULL;
    if(subsets){for(uint32_t s=0;s<subsets->num_subsets;s++){
        const rc_client_subset_t* set=subsets->subsets[s];if(!first)first=set->id;
        rc_client_user_game_summary_t sum;memset(&sum,0,sizeof(sum));rc_client_get_user_subset_summary(g_client,set->id,&sum);
        if(s)append(&j,",");append(&j,"{\"id\":%u,\"title\":",set->id);string(&j,set->title);
        append(&j,",\"badge\":");string(&j,set->badge_url);
        append(&j,",\"total\":%u,\"unlocked\":%u,\"points\":%u,\"pointsUnlocked\":%u}",sum.num_core_achievements,sum.num_unlocked_achievements,sum.points_core,sum.points_unlocked);
    }rc_client_destroy_subset_list(subsets);}
    append(&j,"],\"achievements\":[");int count=0;
    rc_client_achievement_list_t* list=game?rc_client_create_achievement_list(g_client,RC_CLIENT_ACHIEVEMENT_CATEGORY_CORE,RC_CLIENT_ACHIEVEMENT_LIST_GROUPING_LOCK_STATE):NULL;
    if(list){for(uint32_t b=0;b<list->num_buckets;b++)for(uint32_t n=0;n<list->buckets[b].num_achievements;n++){
        const rc_client_achievement_t* a=list->buckets[b].achievements[n];if(count++)append(&j,",");
        uint32_t set=list->buckets[b].subset_id?list->buckets[b].subset_id:first;
        int almost=!a->unlocked&&(a->bucket==RC_CLIENT_ACHIEVEMENT_BUCKET_ALMOST_THERE||a->bucket==RC_CLIENT_ACHIEVEMENT_BUCKET_ACTIVE_CHALLENGE||a->measured_progress[0]);
        // Its badge is in the corner of the game now.
        int tracked=!a->unlocked&&a->bucket==RC_CLIENT_ACHIEVEMENT_BUCKET_ACTIVE_CHALLENGE;
        append(&j,"{\"set\":%u,\"title\":",set);string(&j,a->title);append(&j,",\"description\":");string(&j,a->description);
        append(&j,",\"progress\":");string(&j,a->measured_progress);append(&j,",\"percent\":%.1f",(double)a->measured_percent);
        append(&j,",\"badge\":");string(&j,a->unlocked?a->badge_url:a->badge_locked_url);
        append(&j,",\"points\":%u,\"unlocked\":%s,\"almost\":%s,\"tracked\":%s,\"time\":%lld}",a->points,a->unlocked?"true":"false",almost?"true":"false",tracked?"true":"false",(long long)(a->unlocked?a->unlock_time:0));
    }rc_client_destroy_achievement_list(list);}append(&j,"]}");return json_result(env,&j);
}
JNIEXPORT jbyteArray JNICALL RA_NATIVE(saveProgress)(JNIEnv* env,jobject self){
    (void)self;if(!g_client)return NULL;size_t n=rc_client_progress_size(g_client);uint8_t* data=malloc(n);if(!data)return NULL;
    int result=rc_client_serialize_progress_sized(g_client,data,n);jbyteArray output=result==RC_OK?bytes(env,data,n):NULL;free(data);return output;
}
JNIEXPORT void JNICALL RA_NATIVE(loadProgress)(JNIEnv* env,jobject self,jbyteArray data){
    (void)self;if(!g_client)return;if(!data){rc_client_reset(g_client);return;}
    jsize n=(*env)->GetArrayLength(env,data);jbyte* p=(*env)->GetByteArrayElements(env,data,NULL);
    if(rc_client_deserialize_progress_sized(g_client,(uint8_t*)p,(size_t)n)!=RC_OK)rc_client_reset(g_client);
    (*env)->ReleaseByteArrayElements(env,data,p,JNI_ABORT);
}
