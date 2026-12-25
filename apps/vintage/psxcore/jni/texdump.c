/*
 * Texture dumping for PCSX ReARMed: saves the pictures a PS1 game draws with as PNG files, while it plays.
 *
 * A PlayStation game copies its pictures into video memory (1024x512 halfwords) and then draws polygons and
 * sprites that read from it, usually as 4 or 8-bit indexes with a separate palette. Video memory alone doesn't
 * say where one picture ends or which palette colours it, so this watches both halves:
 *  - renderer_update_caches runs after every copy into video memory: each becomes an Upload, with its own copy
 *    of the data, and owns its pixels until something else is copied over them.
 *  - renderer_do_cmd_list runs for every list of drawing commands: each textured one says which uploads it
 *    reads, how many bits a pixel takes and which palette it uses.
 * The linker's --wrap puts us in front of both (texdump.mk), so the core itself is unchanged.
 *
 * What is written, under the folder given to retro_texdump_start:
 *  textures/tex<4|8>-<data hash>-<palette hash>-<width>x<height>.png
 *      One upload's part of a 256x256 texture page, coloured with one palette. The data hash is XXH3-64 of the
 *      part's halfwords, row by row; the palette hash is XXH3-64 of the palette entries from the lowest to the
 *      highest index the part uses.
 *  backgrounds/vram-write-<XXH3-128 of the upload>.png
 *      A whole 16-bit upload. The name and hash are the ones SwanStation looks replacements up by.
 * Black with no flag bit (0x0000) is what the console treats as see-through: it's transparent in the PNG.
 *
 * Everything runs on the emulation thread except the PNG writing. The core's threaded renderer has to be off
 * (PsxSettings does that while dumping); if it's on, nothing is dumped.
 */

#include <errno.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>
#include <zlib.h>

#include "gpu.h"
#include "gpu_async.h"

#define XXH_INLINE_ALL
#include "xxhash.h"

#define EXPORT __attribute__((visibility("default")))

#define VRAM_W 1024
#define VRAM_H 512
#define MAX_UPLOADS 4096          /* live at once; slot 0 is "nobody" */
#define VIEWS_PER_UPLOAD 24       /* texture pages (and depths) one upload is read through */
#define MAX_PAIRS 65536           /* picture + palette combinations; a power of two */
#define SEEN_SIZE 8192            /* commands already looked at this frame; a power of two */
#define FRAMES_BEFORE_DUMP 3      /* drawn in this many frames first: skips the steps of a fade, and movies */
#define SCREEN_PICTURE_AGE 30     /* frames a picture copied straight to the screen has to stay there */
#define SCREEN_PICTURE_MIN 128    /* and its smallest side; movies arrive in narrower strips */
#define MAX_PALETTES 64           /* of one picture */
#define MAX_FILES 20000           /* in one session */
#define MAX_QUEUE_BYTES (48u << 20)

int  __real_renderer_do_cmd_list(uint32_t *list, int count, uint32_t *ex_regs, int *cycles_sum, int *cycles_last, int *last_cmd);
void __real_renderer_update_caches(int x, int y, int w, int h, int state_changed);

/* One upload read through one texture page: columns [x0, x1) of the upload, as [depth] (0 4-bit, 1 8-bit). */
struct View {
    short x0, x1;
    uint8_t depth, low, high;     /* the lowest and highest index used */
    uint64_t hash;
};

struct Upload {
    uint16_t *data;               /* w x h; NULL when the slot is free */
    short x, y, w, h;
    int owned;                    /* pixels of video memory still showing it */
    uint32_t born, lastDrawn;
    uint8_t drawnFrames;
    uint8_t fromGame;             /* copied in by the game, not moved within video memory */
    uint8_t toScreen;             /* part of it went where the picture is shown or drawn */
    uint8_t written;
    uint8_t viewCount;
    struct View views[VIEWS_PER_UPLOAD];
};

struct Pair {
    uint64_t data, palette;       /* palette 0: the entry counts the picture's palettes */
    uint32_t lastDrawn;
    uint16_t frames;              /* UINT16_MAX: done */
    uint8_t used;
};

struct Job {
    struct Job *next;
    size_t bytes;
    int w, h, depth;              /* w in pixels; depth 0 4-bit, 1 8-bit, 2 16-bit */
    int stride;                   /* halfwords a row */
    uint16_t palette[256];
    char path[1200];
    uint16_t data[];
};

struct Dump {
    char folder[1024];
    uint32_t frame;
    int pairCount;
    uint16_t owner[VRAM_W * VRAM_H];
    struct Upload uploads[MAX_UPLOADS];
    int nextSlot;
    struct Pair pairs[MAX_PAIRS];
    uint64_t seen[SEEN_SIZE];
    /* The PNG writer. */
    pthread_t thread;
    pthread_mutex_t lock;
    pthread_cond_t wake;
    struct Job *first, *last;
    size_t queuedBytes;
    int stopping, files, failed;
};

static struct Dump *d;

/* ---- the PNG writer (its own thread) ---------------------------------------------------------- */

static void put32(uint8_t *p, uint32_t v) {
    p[0] = v >> 24; p[1] = v >> 16; p[2] = v >> 8; p[3] = v;
}

static int chunk(FILE *f, const char *type, const uint8_t *data, uint32_t size) {
    uint8_t head[8], tail[4];
    put32(head, size);
    memcpy(head + 4, type, 4);
    uint32_t crc = crc32(0, head + 4, 4);
    if (size) crc = crc32(crc, data, size);
    put32(tail, crc);
    return fwrite(head, 1, 8, f) == 8 && (!size || fwrite(data, 1, size, f) == size) && fwrite(tail, 1, 4, f) == 4;
}

static void put_pixel(uint8_t *out, uint16_t c) {
    unsigned r = c & 31, g = (c >> 5) & 31, b = (c >> 10) & 31;
    out[0] = (r << 3) | (r >> 2);
    out[1] = (g << 3) | (g >> 2);
    out[2] = (b << 3) | (b >> 2);
    out[3] = c ? 255 : 0;
}

static int write_png(const struct Job *job) {
    size_t row = 1 + (size_t) job->w * 4, size = row * job->h;
    uLongf packed = compressBound(size);
    uint8_t *raw = malloc(size), *out = malloc(packed);
    int ok = 0;
    if (raw && out) {
        for (int y = 0; y < job->h; y++) {
            uint8_t *p = raw + y * row;
            const uint16_t *in = job->data + (size_t) y * job->stride;
            *p++ = 0;   /* no filter */
            for (int x = 0; x < job->w; x++, p += 4) {
                uint16_t c;
                if (job->depth == 0) c = job->palette[(in[x >> 2] >> ((x & 3) * 4)) & 15];
                else if (job->depth == 1) c = job->palette[(in[x >> 1] >> ((x & 1) * 8)) & 255];
                else c = in[x];
                put_pixel(p, c);
            }
        }
        ok = compress2(out, &packed, raw, size, 4) == Z_OK;
    }
    if (ok) {
        char part[sizeof(job->path) + 8];
        snprintf(part, sizeof(part), "%s.part", job->path);
        FILE *f = fopen(part, "wb");
        ok = f != NULL;
        if (f) {
            static const uint8_t magic[8] = {0x89, 'P', 'N', 'G', 13, 10, 26, 10};
            uint8_t head[13] = {0};
            put32(head, job->w);
            put32(head + 4, job->h);
            head[8] = 8;   /* bits a channel */
            head[9] = 6;   /* RGBA */
            ok = fwrite(magic, 1, 8, f) == 8 && chunk(f, "IHDR", head, 13) && chunk(f, "IDAT", out, (uint32_t) packed) &&
                 chunk(f, "IEND", NULL, 0);
            ok = fclose(f) == 0 && ok;
            ok = ok && rename(part, job->path) == 0;
            if (!ok) remove(part);
        }
    }
    free(raw);
    free(out);
    return ok;
}

static void *writer(void *arg) {
    struct Dump *dump = arg;
    pthread_mutex_lock(&dump->lock);
    for (;;) {
        while (!dump->first && !dump->stopping) pthread_cond_wait(&dump->wake, &dump->lock);
        struct Job *job = dump->first;
        if (!job) break;
        dump->first = job->next;
        if (!dump->first) dump->last = NULL;
        pthread_mutex_unlock(&dump->lock);
        /* A file from an earlier session stays as it is: the player may have edited it in place. */
        int ok = access(job->path, F_OK) == 0 || write_png(job);
        pthread_mutex_lock(&dump->lock);
        dump->queuedBytes -= job->bytes;
        if (ok) dump->files++; else dump->failed++;
        free(job);
    }
    pthread_mutex_unlock(&dump->lock);
    return NULL;
}

/* Queues columns [x0, x1) of [u]. False when the writer is too far behind: the caller tries again later. */
static int queue(const struct Upload *u, int x0, int x1, int depth, const uint16_t *palette, const char *name) {
    int stride = x1 - x0;
    size_t bytes = sizeof(struct Job) + (size_t) stride * u->h * 2;
    pthread_mutex_lock(&d->lock);
    int room = d->queuedBytes + bytes <= MAX_QUEUE_BYTES;
    pthread_mutex_unlock(&d->lock);
    struct Job *job = room ? malloc(bytes) : NULL;
    if (!job) return 0;
    job->next = NULL;
    job->bytes = bytes;
    job->stride = stride;
    job->w = depth == 0 ? stride * 4 : depth == 1 ? stride * 2 : stride;
    job->h = u->h;
    job->depth = depth;
    if (palette) memcpy(job->palette, palette, (depth == 0 ? 16 : 256) * 2);
    snprintf(job->path, sizeof(job->path), "%s/%s.png", d->folder, name);
    for (int y = 0; y < u->h; y++) memcpy(job->data + y * stride, u->data + y * u->w + x0, stride * 2);
    pthread_mutex_lock(&d->lock);
    if (d->last) d->last->next = job; else d->first = job;
    d->last = job;
    d->queuedBytes += bytes;
    pthread_cond_signal(&d->wake);
    pthread_mutex_unlock(&d->lock);
    return 1;
}

/* ---- what is in video memory ------------------------------------------------------------------ */

static void drop(struct Upload *u) {
    free(u->data);
    memset(u, 0, sizeof(*u));
}

/* Takes the rectangle from whoever had it, for slot [slot] (0: nobody). */
static void own(int x, int y, int w, int h, int slot) {
    for (int j = 0; j < h; j++) {
        uint16_t *o = d->owner + (size_t) (y + j) * VRAM_W + x;
        for (int i = 0; i < w; i++) {
            if (o[i]) {
                struct Upload *old = &d->uploads[o[i]];
                if (--old->owned == 0) drop(old);
            }
            o[i] = slot;
        }
    }
}

static int overlaps(int x, int y, int w, int h, int x2, int y2, int w2, int h2) {
    return x < x2 + w2 && x2 < x + w && y < y2 + h2 && y2 < y + h;
}

static int on_screen(int x, int y, int w, int h) {
    int left = gpu.ex_regs[3] & 0x3ff, top = (gpu.ex_regs[3] >> 10) & 0x1ff;
    int right = gpu.ex_regs[4] & 0x3ff, bottom = (gpu.ex_regs[4] >> 10) & 0x1ff;
    return overlaps(x, y, w, h, gpu.screen.src_x, gpu.screen.src_y, gpu.screen.w, gpu.screen.h) ||
           overlaps(x, y, w, h, left, top, right - left + 1, bottom - top + 1);
}

/*
 * A game can keep its background off screen and move it onto the screen every frame. The move's source isn't
 * told to us, so the picture it came from is found by its contents: a few of the moved rows, at one place in it.
 */
static void find_moved_background(const uint16_t *data, int w, int h) {
    int probe = w < 64 ? w : 64;
    const uint16_t *row = data + (size_t) (h / 2) * w;
    int plain = 1;
    for (int i = 1; i < probe; i++) plain &= row[i] == row[0];
    if (plain) return;
    for (int s = 1; s < MAX_UPLOADS; s++) {
        struct Upload *u = &d->uploads[s];
        if (!u->data || !u->fromGame || u->toScreen || u->w < SCREEN_PICTURE_MIN || u->h < SCREEN_PICTURE_MIN) continue;
        if (w > u->w || h > u->h) continue;
        for (int y = h / 2; y + (h - h / 2) <= u->h && !u->toScreen; y++) {
            const uint16_t *line = u->data + (size_t) y * u->w;
            for (int x = 0; x + w <= u->w; x++) {
                if (line[x] != row[0] || memcmp(line + x, row, probe * 2)) continue;
                const uint16_t *start = line + x - (size_t) (h / 2) * u->w;
                if (memcmp(start, data, w * 2) || memcmp(start + (size_t) (h - 1) * u->w, data + (size_t) (h - 1) * w, w * 2)) continue;
                u->toScreen = 1;
                u->born = d->frame;
                break;
            }
        }
    }
}

static void uploaded(int x, int y, int w, int h) {
    if (w <= 0 || h <= 0 || x < 0 || y < 0 || x + w > VRAM_W || y + h > VRAM_H) return;   /* wraps around: rare */
    int slot = 0;
    /* Single rows are palettes. A movie shown in 24-bit colour isn't made of textures. */
    if (h > 1 && !(gpu.status & PSX_GPU_STATUS_RGB24)) {
        for (int i = 0; i < MAX_UPLOADS && !slot; i++) {
            int s = (d->nextSlot + i) % MAX_UPLOADS;
            if (s && !d->uploads[s].data) slot = s;
        }
    }
    uint16_t *data = slot ? malloc((size_t) w * h * 2) : NULL;
    if (!data) slot = 0;
    if (slot) {
        struct Upload *u = &d->uploads[slot];
        d->nextSlot = slot + 1;
        for (int j = 0; j < h; j++) memcpy(data + (size_t) j * w, VRAM_MEM_XY(gpu.vram, x, y + j), w * 2);
        u->data = data;
        u->x = x; u->y = y; u->w = w; u->h = h;
        u->owned = w * h;
        u->born = d->frame;
        u->fromGame = x == gpu.dma_start.x && y == gpu.dma_start.y && w == gpu.dma_start.w && h == gpu.dma_start.h &&
                      !gpu.dma_start.is_read;
        u->toScreen = on_screen(x, y, w, h);
        if (!u->fromGame && u->toScreen && w >= 16 && h >= 16) find_moved_background(data, w, h);
    }
    own(x, y, w, h, slot);
}

/* A save state or rewind replaced all of video memory: keep only the uploads whose pixels are still there. */
static void recheck(void) {
    for (int s = 1; s < MAX_UPLOADS; s++) {
        struct Upload *u = &d->uploads[s];
        int same = u->data != NULL;
        for (int j = 0; j < u->h && same; j++) {
            const uint16_t *o = d->owner + (size_t) (u->y + j) * VRAM_W + u->x;
            const uint16_t *now = VRAM_MEM_XY(gpu.vram, u->x, u->y + j), *was = u->data + (size_t) j * u->w;
            for (int i = 0; i < u->w; i++) {
                if (o[i] == s && now[i] != was[i]) { same = 0; break; }
            }
        }
        if (!u->data || same) continue;
        for (int j = 0; j < u->h; j++) {
            uint16_t *o = d->owner + (size_t) (u->y + j) * VRAM_W + u->x;
            for (int i = 0; i < u->w; i++) if (o[i] == s) o[i] = 0;
        }
        drop(u);
    }
}

/* ---- what is drawn ---------------------------------------------------------------------------- */

static struct Pair *pair(uint64_t data, uint64_t palette) {
    uint32_t i = (uint32_t) ((data ^ (palette * 0x9E3779B97F4A7C15ull)) >> 7);
    for (;; i++) {
        struct Pair *p = &d->pairs[i & (MAX_PAIRS - 1)];
        if (p->used && p->data == data && p->palette == palette) return p;
        if (p->used) continue;
        if (d->pairCount >= MAX_PAIRS * 3 / 4) return NULL;
        d->pairCount++;
        p->used = 1;
        p->data = data;
        p->palette = palette;
        return p;
    }
}

static struct View *view(struct Upload *u, int x0, int x1, int depth) {
    for (int i = 0; i < u->viewCount; i++) {
        struct View *v = &u->views[i];
        if (v->x0 == x0 && v->x1 == x1 && v->depth == depth) return v;
    }
    if (u->viewCount >= VIEWS_PER_UPLOAD) return NULL;
    struct View *v = &u->views[u->viewCount++];
    XXH3_state_t hash;
    XXH3_64bits_reset(&hash);
    int low = 255, high = 0;
    for (int y = 0; y < u->h; y++) {
        const uint16_t *row = u->data + (size_t) y * u->w;
        XXH3_64bits_update(&hash, row + x0, (x1 - x0) * 2);
        for (int x = x0; x < x1; x++) {
            int shift = depth == 0 ? 4 : 8, mask = depth == 0 ? 15 : 255;
            for (int b = 0; b < 16; b += shift) {
                int index = (row[x] >> b) & mask;
                if (index < low) low = index;
                if (index > high) high = index;
            }
        }
    }
    v->x0 = x0; v->x1 = x1; v->depth = depth;
    v->low = low; v->high = high;
    v->hash = XXH3_64bits_digest(&hash);
    return v;
}

static int full(void) {
    pthread_mutex_lock(&d->lock);
    int is = d->files >= MAX_FILES;
    pthread_mutex_unlock(&d->lock);
    return is;
}

static void write_whole(struct Upload *u) {
    if (u->written || !u->fromGame || full()) return;
    XXH128_hash_t hash = XXH3_128bits(u->data, (size_t) u->w * u->h * 2);
    struct Pair *p = pair(hash.high64, hash.low64);
    if (!p) return;
    if (p->frames != UINT16_MAX) {
        char name[96];
        snprintf(name, sizeof(name), "backgrounds/vram-write-%016llx%016llx",
                 (unsigned long long) hash.high64, (unsigned long long) hash.low64);
        if (!queue(u, 0, u->w, 2, NULL, name)) return;
        p->frames = UINT16_MAX;
    }
    u->written = 1;
}

/* A drawing command read [u] through the texture page at [pageX], with the palette at [clut]. */
static void drawn(struct Upload *u, int pageX, int depth, uint32_t clut) {
    if (depth == 2) {
        if (u->lastDrawn != d->frame || !u->drawnFrames) {
            u->lastDrawn = d->frame;
            if (u->drawnFrames < 255) u->drawnFrames++;
        }
        if (u->drawnFrames >= FRAMES_BEFORE_DUMP && u->w >= 8 && u->h >= 8) write_whole(u);
        return;
    }
    int x0 = pageX - u->x, x1 = x0 + (depth == 0 ? 64 : 128);
    if (x0 < 0) x0 = 0;
    if (x1 > u->w) x1 = u->w;
    int w = (x1 - x0) * (depth == 0 ? 4 : 2);
    if (w <= 0 || (w < 8 && u->h < 8)) return;
    struct View *v = view(u, x0, x1, depth);
    if (!v) return;
    uint16_t palette[256] = {0};
    int clutX = (clut & 0x3f) * 16, clutY = (clut >> 6) & 0x1ff, colours = depth == 0 ? 16 : 256;
    if (clutX + colours > VRAM_W) colours = VRAM_W - clutX;
    memcpy(palette, VRAM_MEM_XY(gpu.vram, clutX, clutY), colours * 2);
    uint64_t paletteHash = XXH3_64bits(palette + v->low, (v->high - v->low + 1) * 2);
    struct Pair *p = pair(v->hash, paletteHash);
    if (!p || p->frames == UINT16_MAX) return;
    if (p->frames && p->lastDrawn == d->frame) return;
    p->lastDrawn = d->frame;
    if (++p->frames < FRAMES_BEFORE_DUMP) return;
    p->frames--;   /* until it is queued, every later frame tries again */
    if (full()) return;
    struct Pair *count = pair(v->hash, 0);
    if (!count || count->frames >= MAX_PALETTES) return;
    char name[96];
    snprintf(name, sizeof(name), "textures/tex%d-%016llx-%016llx-%dx%d", depth == 0 ? 4 : 8,
             (unsigned long long) v->hash, (unsigned long long) paletteHash, w, u->h);
    if (!queue(u, x0, x1, depth, palette, name)) return;
    p->frames = UINT16_MAX;
    count->frames++;
}

/* Texels [u0, u1] x [v0, v1] of a page were read (inclusive). */
static void sampled(uint32_t page, uint32_t window, uint32_t clut, int u0, int v0, int u1, int v1) {
    int depth = (page >> 7) & 3;
    if (depth == 3) depth = 2;
    if (depth == 2) clut = 0;
    /* A texture window repeats one part of the page, wherever the coordinates point. */
    int maskX = (window & 31) * 8, maskY = ((window >> 5) & 31) * 8;
    if (maskX) { u0 = ((window >> 10) & 31) * 8 & maskX; u1 = u0 + 255 - maskX; }
    if (maskY) { v0 = ((window >> 15) & 31) * 8 & maskY; v1 = v0 + 255 - maskY; }
    if (u1 > 255) { u0 = 0; u1 = 255; }   /* wraps around the page */
    if (v1 > 255) { v0 = 0; v1 = 255; }

    /* The same picture is usually drawn many times a frame: look at each once. */
    uint64_t key = (uint64_t) (page & 0x1ff) | (uint64_t) (clut & 0x7fff) << 9 | (uint64_t) u0 << 24 | (uint64_t) v0 << 32 |
                   (uint64_t) u1 << 40 | (uint64_t) v1 << 48;
    key = XXH3_64bits_withSeed(&key, 8, d->frame) | 1;
    uint64_t *seen = &d->seen[(key >> 20) & (SEEN_SIZE - 1)];
    if (*seen == key) return;
    *seen = key;

    int pageX = (page & 15) * 64, pageY = (page & 16) ? 256 : 0, shift = 2 - depth;
    int x0 = pageX + (u0 >> shift), x1 = pageX + (u1 >> shift), y0 = pageY + v0, y1 = pageY + v1;
    if (x1 >= VRAM_W) x1 = VRAM_W - 1;
    int last = 0;
    for (int y = y0;; y = y + 8 < y1 ? y + 8 : y1) {
        for (int x = x0; x <= x1; x = x + 4 < x1 || x == x1 ? x + 4 : x1) {
            int slot = d->owner[y * VRAM_W + x];
            if (slot && slot != last) drawn(&d->uploads[slot], pageX, depth, clut);
            last = slot;
        }
        if (y >= y1) break;
    }
}

static void scan(const uint32_t *list, int count, uint32_t page, uint32_t window) {
    for (int pos = 0; pos < count;) {
        const uint32_t *c = list + pos;
        int cmd = c[0] >> 24, len = 1 + cmd_lengths[cmd];
        if (pos + len > count) return;
        if ((cmd & 0xe8) == 0x48) {
            /* A line through any number of points, ended by a marker. */
            int step = cmd & 0x10 ? 2 : 1, i = step == 2 ? 4 : 3;
            while (pos + i < count && (c[i] & 0xf000f000) != 0x50005000) i += step;
            len = i + 1;
        } else if ((cmd & 0xe4) == 0x24) {
            int step = cmd & 0x10 ? 3 : 2, corners = cmd & 8 ? 4 : 3;
            int u0 = 255, v0 = 255, u1 = 0, v1 = 0;
            for (int i = 0; i < corners; i++) {
                int u = c[2 + i * step] & 0xff, v = (c[2 + i * step] >> 8) & 0xff;
                if (u < u0) u0 = u;
                if (u > u1) u1 = u;
                if (v < v0) v0 = v;
                if (v > v1) v1 = v;
            }
            /* The far edge often names the first texel past the picture, which isn't drawn. */
            if (u1 > u0) u1--;
            if (v1 > v0) v1--;
            page = (page & ~0x1ffu) | ((c[2 + step] >> 16) & 0x1ff);
            sampled(page, window, c[2] >> 16, u0, v0, u1, v1);
        } else if ((cmd & 0xe4) == 0x64) {
            int size = (cmd >> 3) & 3, w = size == 1 ? 1 : size == 2 ? 8 : 16, h = w;
            if (size == 0) { w = c[3] & 0x3ff; h = (c[3] >> 16) & 0x1ff; }
            int u = c[2] & 0xff, v = (c[2] >> 8) & 0xff;
            if (w && h) sampled(page, window, c[2] >> 16, u, v, u + w - 1, v + h - 1);
        } else if (cmd == 0xe1) {
            page = c[0];
        } else if (cmd == 0xe2) {
            window = c[0];
        }
        pos += len;
    }
}

int __wrap_renderer_do_cmd_list(uint32_t *list, int count, uint32_t *ex_regs, int *cycles_sum, int *cycles_last, int *last_cmd) {
    uint32_t page = ex_regs[1], window = ex_regs[2];
    int done = __real_renderer_do_cmd_list(list, count, ex_regs, cycles_sum, cycles_last, last_cmd);
    if (d && !gpu_async_enabled(&gpu)) scan(list, done, page, window);
    return done;
}

void __wrap_renderer_update_caches(int x, int y, int w, int h, int state_changed) {
    __real_renderer_update_caches(x, y, w, h, state_changed);
    if (!d || state_changed || gpu_async_enabled(&gpu)) return;
    if (w == VRAM_W && h == VRAM_H) recheck();
    else uploaded(x, y, w, h);
}

/* ---- for the app (core.c), on the emulation thread between frames ------------------------------ */

EXPORT void retro_texdump_stop(void);

/* Starts dumping into [folder], made if missing. 0 when it can't be written. */
EXPORT int retro_texdump_start(const char *folder) {
    retro_texdump_stop();
    struct Dump *dump = calloc(1, sizeof(*dump));
    if (!dump) return 0;
    snprintf(dump->folder, sizeof(dump->folder), "%s", folder);
    static const char *const parts[] = {"", "/textures", "/backgrounds"};
    for (int i = 0; i < 3; i++) {
        char path[1100];
        snprintf(path, sizeof(path), "%s%s", folder, parts[i]);
        if (mkdir(path, 0775) != 0 && errno != EEXIST) { free(dump); return 0; }
    }
    pthread_mutex_init(&dump->lock, NULL);
    pthread_cond_init(&dump->wake, NULL);
    if (pthread_create(&dump->thread, NULL, writer, dump) != 0) { free(dump); return 0; }
    d = dump;
    return 1;
}

/* Finishes the files still waiting, then stops. */
EXPORT void retro_texdump_stop(void) {
    if (!d) return;
    pthread_mutex_lock(&d->lock);
    d->stopping = 1;
    pthread_cond_signal(&d->wake);
    pthread_mutex_unlock(&d->lock);
    pthread_join(d->thread, NULL);
    pthread_cond_destroy(&d->wake);
    pthread_mutex_destroy(&d->lock);
    for (int s = 1; s < MAX_UPLOADS; s++) free(d->uploads[s].data);
    free(d);
    d = NULL;
}

/* Call after every frame. Returns how many pictures are saved, or -1 when files can't be written. */
EXPORT int retro_texdump_frame(void) {
    if (!d) return 0;
    d->frame++;
    if (d->frame % 10 == 0) {
        for (int s = 1; s < MAX_UPLOADS; s++) {
            struct Upload *u = &d->uploads[s];
            if (!u->data || !u->toScreen || u->written || d->frame - u->born < SCREEN_PICTURE_AGE) continue;
            if (u->w < SCREEN_PICTURE_MIN || u->h < SCREEN_PICTURE_MIN || u->owned < u->w * u->h * 3 / 4) continue;
            write_whole(u);
        }
    }
    pthread_mutex_lock(&d->lock);
    int files = d->failed && !d->files ? -1 : d->files;
    pthread_mutex_unlock(&d->lock);
    return files;
}
