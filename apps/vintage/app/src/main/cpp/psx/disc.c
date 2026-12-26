// PlayStation discs, read by the app itself (the core reads them on its own while it plays):
//
//  - a CD reader for rcheevos, so RetroAchievements can hash a disc: rcheevos' own reader for
//    .cue/.bin, .iso and the like, and libchdr (from engine/pcsx_rearmed/deps) for .chd;
//  - the disc's serial ("SLUS-00892"), from SYSTEM.CNF on the disc or PARAM.SFO in a .pbp, which
//    the app uses as the game's identity (its save folder, pack and cheat matching).
//
// Paths are the ones PlayerActivity's DiscMount laid out: real files (links to the player's).

#include <ctype.h>
#include <jni.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
#include <android/log.h>

#include <libchdr/chd.h>
#include <libchdr/cdrom.h>
#include <rc_hash.h>

#include "disc.h"
#include "fdfile.h"

#define LOG_TAG "PS1DuoDisc"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

/* ---- CHD tracks -------------------------------------------------------------------------- */

struct ChdTrack {
    chd_file* chd;
    FILE* file;           /* what chd reads, over the descriptor the app holds (fdfile.h); closed after chd */
    uint32_t chdFrame;    /* where the track's first data frame is in the CHD (stored pregap skipped) */
    uint32_t firstSector; /* its first sector as the disc numbers them */
    uint32_t frames;      /* data frames, without the stored pregap */
    uint32_t dataOffset;  /* where the 2048 user bytes start in a stored frame */
    uint32_t hunkBytes;
    uint32_t cachedHunk;
    uint8_t* hunk;
};

static bool has_extension(const char* path, const char* ext) {
    const char* dot = strrchr(path, '.');
    return dot && strcasecmp(dot + 1, ext) == 0;
}

/* Where the user data starts in a stored frame of this track type. */
static uint32_t data_offset(const char* type) {
    if (strcmp(type, "MODE1_RAW") == 0) return 16;
    if (strcmp(type, "MODE2_RAW") == 0) return 24;
    if (strcmp(type, "MODE2") == 0) return 8;
    return 0; /* MODE1, MODE2_FORM1, AUDIO: stored as they are */
}

static void chd_close_file(chd_file* chd, FILE* file) {
    chd_close(chd);
    if (file) fclose(file);
}

static void* chd_open_track(const char* path, uint32_t track) {
    chd_file* chd = NULL;
    FILE* file = gbaduo_fd_fopen_read(path);
    if (!file) return NULL;
    if (chd_open_file(file, CHD_OPEN_READ, NULL, &chd) != CHDERR_NONE) {
        fclose(file);
        return NULL;
    }
    const chd_header* header = chd_get_header(chd);
    if (!header || header->hunkbytes % CD_FRAME_SIZE != 0) {
        chd_close_file(chd, file);
        return NULL;
    }

    struct ChdTrack found;
    memset(&found, 0, sizeof(found));
    bool have = false;
    uint32_t chdFrame = 0, sector = 0, largest = 0;
    for (uint32_t index = 0; index < CD_MAX_TRACKS; index++) {
        char meta[256];
        uint32_t length = 0;
        int number = 0, frames = 0, pregap = 0, postgap = 0;
        char type[32] = "", subtype[32] = "", pgtype[32] = "", pgsub[32] = "";
        if (chd_get_metadata(chd, CDROM_TRACK_METADATA2_TAG, index, meta, sizeof(meta) - 1, &length, NULL, NULL) == CHDERR_NONE) {
            meta[length < sizeof(meta) ? length : sizeof(meta) - 1] = '\0';
            if (sscanf(meta, CDROM_TRACK_METADATA2_FORMAT, &number, type, subtype, &frames, &pregap, pgtype, pgsub, &postgap) < 4) break;
        } else if (chd_get_metadata(chd, CDROM_TRACK_METADATA_TAG, index, meta, sizeof(meta) - 1, &length, NULL, NULL) == CHDERR_NONE) {
            meta[length < sizeof(meta) ? length : sizeof(meta) - 1] = '\0';
            if (sscanf(meta, CDROM_TRACK_METADATA_FORMAT, &number, type, subtype, &frames) < 4) break;
        } else {
            break;
        }
        /* A pregap whose type starts with 'V' is stored in the file, in front of the track's own frames. */
        uint32_t storedPregap = pgtype[0] == 'V' ? (uint32_t) pregap : 0;
        uint32_t dataFrames = (uint32_t) frames > storedPregap ? (uint32_t) frames - storedPregap : 0;
        /* Every track after the first starts after its pregap (track 1's 2 seconds come before sector 0). */
        if (number > 1) sector += (uint32_t) pregap;
        bool audio = strcmp(type, "AUDIO") == 0;
        bool wanted = track == (uint32_t) number ||
            (track == RC_HASH_CDTRACK_FIRST_DATA && !audio && !have) ||
            track == RC_HASH_CDTRACK_LAST ||
            (track == RC_HASH_CDTRACK_LARGEST && dataFrames > largest);
        if (wanted && (track != RC_HASH_CDTRACK_FIRST_DATA || !have)) {
            found.chdFrame = chdFrame + storedPregap;
            found.firstSector = sector;
            found.frames = dataFrames;
            found.dataOffset = data_offset(type);
            if (dataFrames > largest) largest = dataFrames;
            have = true;
        }
        sector += dataFrames + (uint32_t) postgap;
        chdFrame += ((uint32_t) frames + CD_TRACK_PADDING - 1) / CD_TRACK_PADDING * CD_TRACK_PADDING;
    }
    if (!have) {
        chd_close_file(chd, file);
        return NULL;
    }
    struct ChdTrack* handle = calloc(1, sizeof(*handle));
    uint8_t* hunk = malloc(header->hunkbytes);
    if (!handle || !hunk) {
        free(handle);
        free(hunk);
        chd_close_file(chd, file);
        return NULL;
    }
    *handle = found;
    handle->chd = chd;
    handle->file = file;
    handle->hunkBytes = header->hunkbytes;
    handle->cachedHunk = UINT32_MAX;
    handle->hunk = hunk;
    return handle;
}

static size_t chd_read_sector(struct ChdTrack* track, uint32_t sector, void* buffer, size_t requested) {
    if (sector < track->firstSector || sector - track->firstSector >= track->frames) return 0;
    uint32_t frame = track->chdFrame + (sector - track->firstSector);
    uint32_t perHunk = track->hunkBytes / CD_FRAME_SIZE;
    uint32_t hunk = frame / perHunk;
    if (hunk != track->cachedHunk) {
        if (chd_read(track->chd, hunk, track->hunk) != CHDERR_NONE) return 0;
        track->cachedHunk = hunk;
    }
    size_t available = CD_MAX_SECTOR_DATA - track->dataOffset;
    if (requested > available) requested = available;
    memcpy(buffer, track->hunk + (size_t) (frame % perHunk) * CD_FRAME_SIZE + track->dataOffset, requested);
    return requested;
}

/* ---- the reader rcheevos gets: CHD here, everything else its own ------------------------- */

/* ---- rcheevos file reader: the library's files through the descriptors the app holds ------------ */

static void* RC_CCONV file_open(const char* path) { return gbaduo_fd_fopen_read(path); }
static void RC_CCONV file_seek(void* file, int64_t offset, int origin) { fseeko((FILE*) file, (off_t) offset, origin); }
static int64_t RC_CCONV file_tell(void* file) { return (int64_t) ftello((FILE*) file); }
static size_t RC_CCONV file_read(void* file, void* buffer, size_t bytes) { return fread(buffer, 1, bytes, (FILE*) file); }
static void RC_CCONV file_close(void* file) { fclose((FILE*) file); }

void gbaduo_disc_filereader(rc_hash_filereader_t* reader) {
    reader->open = file_open;
    reader->seek = file_seek;
    reader->tell = file_tell;
    reader->read = file_read;
    reader->close = file_close;
}

struct Track {
    bool chd;
    void* inner;
};

static rc_hash_cdreader_t g_default;
static bool g_defaultReady;

static void ensure_default(void) {
    if (!g_defaultReady) {
        rc_hash_get_default_cdreader(&g_default);
        g_defaultReady = true;
    }
}

static void* wrap(bool chd, void* inner) {
    if (!inner) return NULL;
    struct Track* track = malloc(sizeof(*track));
    if (!track) {
        if (chd) {
            chd_close_file(((struct ChdTrack*) inner)->chd, ((struct ChdTrack*) inner)->file);
            free(((struct ChdTrack*) inner)->hunk);
            free(inner);
        } else if (g_default.close_track) {
            g_default.close_track(inner);
        }
        return NULL;
    }
    track->chd = chd;
    track->inner = inner;
    return track;
}

static void* RC_CCONV reader_open_track_iterator(const char* path, uint32_t track, const struct rc_hash_iterator* iterator) {
    ensure_default();
    if (has_extension(path, "chd")) return wrap(true, chd_open_track(path, track));
    /* rcheevos' own reader keeps using the iterator's file callbacks: it must outlive the track. */
    if (iterator && g_default.open_track_iterator) return wrap(false, g_default.open_track_iterator(path, track, iterator));
    return wrap(false, g_default.open_track ? g_default.open_track(path, track) : NULL);
}

static void* RC_CCONV reader_open_track(const char* path, uint32_t track) {
    return reader_open_track_iterator(path, track, NULL);
}

static size_t RC_CCONV reader_read_sector(void* handle, uint32_t sector, void* buffer, size_t requested) {
    struct Track* track = handle;
    if (!track) return 0;
    if (track->chd) return chd_read_sector(track->inner, sector, buffer, requested);
    return g_default.read_sector ? g_default.read_sector(track->inner, sector, buffer, requested) : 0;
}

static void RC_CCONV reader_close_track(void* handle) {
    struct Track* track = handle;
    if (!track) return;
    if (track->chd) {
        struct ChdTrack* chd = track->inner;
        chd_close_file(chd->chd, chd->file);
        free(chd->hunk);
        free(chd);
    } else if (g_default.close_track) {
        g_default.close_track(track->inner);
    }
    free(track);
}

static uint32_t RC_CCONV reader_first_track_sector(void* handle) {
    struct Track* track = handle;
    if (!track) return 0;
    if (track->chd) return ((struct ChdTrack*) track->inner)->firstSector;
    return g_default.first_track_sector ? g_default.first_track_sector(track->inner) : 0;
}

void gbaduo_disc_cdreader(rc_hash_cdreader_t* reader) {
    ensure_default();
    memset(reader, 0, sizeof(*reader));
    reader->open_track = reader_open_track;
    reader->open_track_iterator = reader_open_track_iterator;
    reader->read_sector = reader_read_sector;
    reader->close_track = reader_close_track;
    reader->first_track_sector = reader_first_track_sector;
}

/* ---- the serial ---------------------------------------------------------------------------- */

static uint32_t le32(const uint8_t* p) {
    return (uint32_t) p[0] | ((uint32_t) p[1] << 8) | ((uint32_t) p[2] << 16) | ((uint32_t) p[3] << 24);
}

/*
 * "cdrom:\SLUS_008.92;1" (or "cdrom:SCES_012.34") -> "SLUS-00892": the file name, '_' as '-', no '.' or version.
 * False when it doesn't look like a serial (four letters, then digits).
 */
static bool serial_from_boot(const char* boot, char* out, size_t size) {
    const char* name = boot;
    for (const char* p = boot; *p; p++) {
        if (*p == '\\' || *p == ':' || *p == '/') name = p + 1;
    }
    size_t n = 0;
    for (const char* p = name; *p && *p != ';' && !isspace((unsigned char) *p) && n + 1 < size; p++) {
        if (*p == '.') continue;
        out[n++] = *p == '_' ? '-' : (char) toupper((unsigned char) *p);
    }
    out[n] = '\0';
    if (n < 6) return false;
    for (int i = 0; i < 4; i++) if (!isalpha((unsigned char) out[i])) return false;
    if (out[4] != '-' && !isdigit((unsigned char) out[4])) return false;
    return true;
}

/* A file's first sector and size in the root directory of an ISO 9660 track; 0 when it isn't there. */
static uint32_t find_root_file(void* track, const char* name, uint32_t* size) {
    uint8_t sector[2048];
    uint32_t first = reader_first_track_sector(track);
    if (reader_read_sector(track, first + 16, sector, sizeof(sector)) < 2048) return 0;
    if (memcmp(sector + 1, "CD001", 5) != 0) return 0;
    uint32_t dir = le32(sector + 156 + 2);
    uint32_t dirSize = le32(sector + 156 + 10);
    size_t nameLength = strlen(name);
    for (uint32_t offset = 0; offset < dirSize && offset < 16 * 2048; offset += 2048) {
        if (reader_read_sector(track, dir + offset / 2048, sector, sizeof(sector)) < 2048) return 0;
        for (uint32_t i = 0; i < 2048;) {
            uint8_t length = sector[i];
            if (length == 0 || i + length > 2048) break; /* the rest of this sector is padding */
            uint8_t idLength = sector[i + 32];
            const char* id = (const char*) sector + i + 33;
            if (idLength >= nameLength && strncasecmp(id, name, nameLength) == 0 &&
                (idLength == nameLength || id[nameLength] == ';')) {
                if (size) *size = le32(sector + i + 10);
                return le32(sector + i + 2);
            }
            i += length;
        }
    }
    return 0;
}

static bool disc_serial(const char* path, char* out, size_t size) {
    ensure_default();
    rc_hash_iterator_t iterator;
    rc_hash_initialize_iterator(&iterator, path, NULL, 0);
    gbaduo_disc_filereader(&iterator.callbacks.filereader);
    void* track = reader_open_track_iterator(path, RC_HASH_CDTRACK_FIRST_DATA, &iterator);
    if (!track) track = reader_open_track_iterator(path, 1, &iterator);
    if (!track) {
        rc_hash_destroy_iterator(&iterator);
        return false;
    }
    bool ok = false;
    uint32_t length = 0;
    uint32_t cnf = find_root_file(track, "SYSTEM.CNF", &length);
    if (cnf) {
        char text[2049];
        size_t n = reader_read_sector(track, cnf, text, 2048);
        text[n] = '\0';
        if (length < n) text[length] = '\0';
        for (char* line = text; line && *line; ) {
            char* end = strpbrk(line, "\r\n");
            if (end) *end = '\0';
            while (isspace((unsigned char) *line)) line++;
            if (strncasecmp(line, "BOOT", 4) == 0 && (line[4] == ' ' || line[4] == '=' || line[4] == '\t')) {
                char* value = strchr(line, '=');
                if (value) {
                    value++;
                    while (isspace((unsigned char) *value)) value++;
                    ok = serial_from_boot(value, out, size);
                }
                break;
            }
            line = end ? end + 1 : NULL;
        }
    }
    reader_close_track(track);
    rc_hash_destroy_iterator(&iterator);
    return ok;
}

/* A PlayStation EBOOT.PBP: PARAM.SFO first, whose DISC_ID ("SLUS00892") is the first disc's serial. */
static bool pbp_serial(const char* path, char* out, size_t size) {
    FILE* file = gbaduo_fd_fopen_read(path);
    if (!file) return false;
    uint8_t header[40];
    bool ok = false;
    if (fread(header, 1, sizeof(header), file) == sizeof(header) && memcmp(header, "\0PBP", 4) == 0) {
        uint32_t sfo = le32(header + 8), next = le32(header + 12);
        uint32_t length = next > sfo ? next - sfo : 0;
        if (length >= 20 && length <= 64 * 1024 && fseek(file, (long) sfo, SEEK_SET) == 0) {
            uint8_t* data = malloc(length);
            if (data && fread(data, 1, length, file) == length && memcmp(data, "\0PSF", 4) == 0) {
                uint32_t keys = le32(data + 8), values = le32(data + 12), count = le32(data + 16);
                for (uint32_t i = 0; i < count && 20 + (i + 1) * 16 <= length; i++) {
                    const uint8_t* entry = data + 20 + i * 16;
                    uint32_t keyAt = keys + (entry[0] | (entry[1] << 8));
                    uint32_t valueAt = values + le32(entry + 12);
                    uint32_t valueLength = le32(entry + 4);
                    if (keyAt >= length || valueAt >= length || valueLength > length - valueAt) continue;
                    if (strncmp((const char*) data + keyAt, "DISC_ID", length - keyAt) != 0) continue;
                    char id[16];
                    size_t n = valueLength < sizeof(id) - 1 ? valueLength : sizeof(id) - 1;
                    memcpy(id, data + valueAt, n);
                    id[n] = '\0';
                    n = strlen(id);
                    if (n >= 9 && size > 10) { /* "SLUS00892" -> "SLUS-00892" */
                        snprintf(out, size, "%.4s-%s", id, id + 4);
                        for (char* p = out; *p; p++) *p = (char) toupper((unsigned char) *p);
                        ok = true;
                    }
                    break;
                }
            }
            free(data);
        }
    }
    fclose(file);
    return ok;
}

/* The first disc an .m3u lists, beside it. */
static bool m3u_first(const char* path, char* out, size_t size) {
    FILE* file = gbaduo_fd_fopen_read(path);
    if (!file) return false;
    char line[1024];
    bool ok = false;
    while (fgets(line, sizeof(line), file)) {
        line[strcspn(line, "\r\n")] = '\0';
        char* entry = line;
        while (isspace((unsigned char) *entry)) entry++;
        if (!*entry || *entry == '#') continue;
        const char* slash = strrchr(path, '/');
        if (entry[0] == '/' || !slash) snprintf(out, size, "%s", entry);
        else snprintf(out, size, "%.*s/%s", (int) (slash - path), path, entry);
        ok = true;
        break;
    }
    fclose(file);
    return ok;
}

bool gbaduo_disc_serial(const char* path, char* out, size_t size) {
    out[0] = '\0';
    if (!path || !*path) return false;
    if (has_extension(path, "m3u")) {
        char first[1024];
        return m3u_first(path, first, sizeof(first)) && !has_extension(first, "m3u") && gbaduo_disc_serial(first, out, size);
    }
    if (has_extension(path, "pbp")) return pbp_serial(path, out, size);
    if (has_extension(path, "exe")) return false;
    bool ok = disc_serial(path, out, size);
    if (!ok) out[0] = '\0';
    return ok;
}

/* libvdp_disc.so only (NativeDisc): the library reads serials whatever console's core is loaded. */
#ifdef VDP_DISC_JNI
/* The serial of the disc at [path] ("SLUS-00892"), or null when it has none the app can read. Blocking. */
JNIEXPORT jstring JNICALL
Java_com_khumam_gbaduo_emu_NativeDisc_serial(JNIEnv* env, jclass clazz, jstring path) {
    const char* chars = path ? (*env)->GetStringUTFChars(env, path, NULL) : NULL;
    if (!chars) return NULL;
    char serial[32];
    bool ok = gbaduo_disc_serial(chars, serial, sizeof(serial));
    LOGI("serial of %s: %s", chars, ok ? serial : "(none)");
    (*env)->ReleaseStringUTFChars(env, path, chars);
    return ok ? (*env)->NewStringUTF(env, serial) : NULL;
}

/*
 * The data of the .chd at [path] as one run of 2048-byte sectors, for telling a PSP disc from a PS1 one (PspDisc.kt).
 * A PSP disc is usually a "DVD" CHD, whose hunks are the sectors themselves; one made as a CD has them in track 1.
 */
struct ChdData {
    struct ChdTrack* track; /* a CD CHD's; NULL for a DVD one, which the rest is for */
    chd_file* chd;
    FILE* file;
    uint32_t hunkBytes;
    uint64_t size;
    uint32_t cachedHunk;
    uint8_t* hunk;
};

static void chd_data_free(struct ChdData* data) {
    if (data->track) {
        chd_close_file(data->track->chd, data->track->file);
        free(data->track->hunk);
        free(data->track);
    } else if (data->chd) {
        chd_close_file(data->chd, data->file);
    }
    free(data->hunk);
    free(data);
}

JNIEXPORT jlong JNICALL
Java_com_khumam_gbaduo_emu_NativeDisc_chdOpen(JNIEnv* env, jclass clazz, jstring path) {
    const char* chars = path ? (*env)->GetStringUTFChars(env, path, NULL) : NULL;
    if (!chars) return 0;
    struct ChdData* data = calloc(1, sizeof(*data));
    if (data && !(data->track = chd_open_track(chars, 1))) {
        data->file = gbaduo_fd_fopen_read(chars);
        if (data->file && chd_open_file(data->file, CHD_OPEN_READ, NULL, &data->chd) != CHDERR_NONE) {
            fclose(data->file);
            data->chd = NULL;
        }
        const chd_header* header = data->file && data->chd ? chd_get_header(data->chd) : NULL;
        if (header) {
            data->hunkBytes = header->hunkbytes;
            data->size = header->logicalbytes;
            data->cachedHunk = UINT32_MAX;
            data->hunk = malloc(header->hunkbytes);
        }
        if (!data->hunk) {
            chd_data_free(data);
            data = NULL;
        }
    }
    (*env)->ReleaseStringUTFChars(env, path, chars);
    return (jlong) (intptr_t) data;
}

/* Up to [length] bytes at [position] into [out] at [offset]; how many, 0 at the end, -1 for a block that can't be read. */
JNIEXPORT jint JNICALL
Java_com_khumam_gbaduo_emu_NativeDisc_chdRead(JNIEnv* env, jclass clazz, jlong handle, jlong position, jbyteArray out, jint offset, jint length) {
    struct ChdData* data = (struct ChdData*) (intptr_t) handle;
    if (!data || position < 0 || length <= 0) return 0;
    uint8_t sector[CD_MAX_SECTOR_DATA];
    const uint8_t* from;
    size_t available;
    if (data->track) {
        size_t at = (size_t) (position % 2048);
        size_t got = position / 2048 > UINT32_MAX ? 0 : chd_read_sector(data->track, (uint32_t) (position / 2048), sector, 2048);
        if (got <= at) return 0;
        from = sector + at;
        available = got - at;
    } else {
        if ((uint64_t) position >= data->size) return 0;
        uint32_t hunk = (uint32_t) ((uint64_t) position / data->hunkBytes);
        if (hunk != data->cachedHunk) {
            data->cachedHunk = UINT32_MAX;
            if (chd_read(data->chd, hunk, data->hunk) != CHDERR_NONE) return -1;
            data->cachedHunk = hunk;
        }
        size_t at = (size_t) ((uint64_t) position % data->hunkBytes);
        from = data->hunk + at;
        available = data->hunkBytes - at;
    }
    jsize count = (jsize) (available < (size_t) length ? available : (size_t) length);
    (*env)->SetByteArrayRegion(env, out, offset, count, (const jbyte*) from);
    return (*env)->ExceptionCheck(env) ? -1 : count;
}

JNIEXPORT void JNICALL
Java_com_khumam_gbaduo_emu_NativeDisc_chdClose(JNIEnv* env, jclass clazz, jlong handle) {
    if (handle) chd_data_free((struct ChdData*) (intptr_t) handle);
}
#endif
