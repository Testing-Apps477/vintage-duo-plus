#include "art.h"

#include <math.h>
#include <stdlib.h>
#include <string.h>

static uint32_t be32(const uint8_t* p) {
    return ((uint32_t) p[0] << 24) | ((uint32_t) p[1] << 16) | ((uint32_t) p[2] << 8) | p[3];
}
static uint16_t be16(const uint8_t* p) { return (uint16_t) ((p[0] << 8) | p[1]); }
static int16_t bes16(const uint8_t* p) { return (int16_t) be16(p); }

bool art_yaz0(const uint8_t* in, size_t size, uint8_t* out, size_t outSize) {
    if (size < 16 || memcmp(in, "Yaz0", 4) != 0 || be32(in + 4) != outSize) return false;
    size_t from = 16, to = 0;
    while (to < outSize) {
        if (from >= size) return false;
        uint8_t flags = in[from++];
        for (int bit = 7; bit >= 0 && to < outSize; bit--) {
            if (flags >> bit & 1) {
                if (from >= size) return false;
                out[to++] = in[from++];
                continue;
            }
            if (from + 2 > size) return false;
            uint8_t a = in[from], b = in[from + 1];
            from += 2;
            size_t back = (size_t) ((a & 0x0F) << 8 | b) + 1, length = a >> 4;
            if (length == 0) {
                if (from >= size) return false;
                length = (size_t) in[from++] + 0x12;
            } else {
                length += 2;
            }
            if (back > to) return false;
            for (; length > 0 && to < outSize; length--, to++) out[to] = out[to - back];
        }
    }
    return true;
}

static const struct { const char* name; int bits; } FORMATS[ART_FORMATS] = {
    {"rgba32", 32}, {"rgba16", 16}, {"ia16", 16}, {"ia8", 8}, {"ia4", 4}, {"i8", 8}, {"i4", 4}, {"ci8", 8}, {"ci4", 4},
};

int art_format(const char* name) {
    for (int i = 0; i < ART_FORMATS; i++) if (strcmp(name, FORMATS[i].name) == 0) return i;
    return -1;
}

int art_bits(int format) { return FORMATS[format].bits; }

static uint32_t argb(uint32_t a, uint32_t r, uint32_t g, uint32_t b) { return a << 24 | r << 16 | g << 8 | b; }

static uint32_t rgba5551(uint16_t c) {
    uint32_t r = c >> 11 & 31, g = c >> 6 & 31, b = c >> 1 & 31;
    return argb((c & 1) * 255u, r << 3 | r >> 2, g << 3 | g >> 2, b << 3 | b >> 2);
}

uint32_t art_texel(int format, const uint8_t* data, size_t size, size_t index, const uint16_t* palette) {
    size_t bits = (size_t) art_bits(format), at = bits == 4 ? index / 2 : index * (bits / 8);
    if (at + (bits + 7) / 8 > size) return 0;
    const uint8_t* p = data + at;
    uint32_t nibble = index & 1 ? p[0] & 15u : p[0] >> 4;
    uint32_t v;
    switch (format) {
        case ART_RGBA32: return argb(p[3], p[0], p[1], p[2]);
        case ART_RGBA16: return rgba5551(be16(p));
        case ART_IA16: return argb(p[1], p[0], p[0], p[0]);
        case ART_IA8: v = (p[0] >> 4) * 17u; return argb((p[0] & 15u) * 17u, v, v, v);
        case ART_IA4: v = (nibble >> 1) * 255u / 7u; return argb((nibble & 1) * 255u, v, v, v);
        case ART_I8: return argb(p[0], p[0], p[0], p[0]);
        case ART_I4: v = nibble * 17u; return argb(v, v, v, v);
        case ART_CI8: return rgba5551(palette[p[0]]);
        default: return rgba5551(palette[nibble]);
    }
}

/* Where output pixel [i] of [out] samples a side of [in] pixels whose borders are [s0]/[s1], drawn [d0]/[d1] wide. */
static float frame_at(int i, int in, int out, int s0, int s1, int d0, int d1) {
    float p = (float) i + .5f;
    if (p < (float) d0) return p * (float) s0 / (float) d0;
    if (p > (float) (out - d1)) return (float) in - ((float) out - p) * (float) s1 / (float) d1;
    int middle = out - d0 - d1;
    return (float) s0 + (p - (float) d0) * (float) (in - s0 - s1) / (float) (middle > 0 ? middle : 1);
}

void art_frame(const uint32_t* in, int w, int h, const struct ArtFrame* f, uint32_t* out) {
    for (int y = 0; y < f->height; y++) {
        float fy = frame_at(y, h, f->height, f->src[1], f->src[3], f->dst[1], f->dst[3]) - .5f;
        int y0 = (int) floorf(fy), wy = (int) ((fy - (float) y0) * 256.f);
        int ya = y0 < 0 ? 0 : y0 >= h ? h - 1 : y0, yb = y0 + 1 < 0 ? 0 : y0 + 1 >= h ? h - 1 : y0 + 1;
        for (int x = 0; x < f->width; x++) {
            float fx = frame_at(x, w, f->width, f->src[0], f->src[2], f->dst[0], f->dst[2]) - .5f;
            int x0 = (int) floorf(fx), wx = (int) ((fx - (float) x0) * 256.f);
            int xa = x0 < 0 ? 0 : x0 >= w ? w - 1 : x0, xb = x0 + 1 < 0 ? 0 : x0 + 1 >= w ? w - 1 : x0 + 1;
            const uint32_t c[4] = {in[ya * w + xa], in[ya * w + xb], in[yb * w + xa], in[yb * w + xb]};
            const uint32_t k[4] = {(uint32_t) ((256 - wx) * (256 - wy)), (uint32_t) (wx * (256 - wy)),
                                   (uint32_t) ((256 - wx) * wy), (uint32_t) (wx * wy)};
            /* weighted by alpha, so a clear pixel's colour doesn't bleed in */
            uint64_t a = 0, r = 0, g = 0, b = 0;
            for (int i = 0; i < 4; i++) {
                uint64_t ka = (uint64_t) k[i] * (c[i] >> 24);
                a += ka;
                r += ka * (c[i] >> 16 & 255);
                g += ka * (c[i] >> 8 & 255);
                b += ka * (c[i] & 255);
            }
            out[y * f->width + x] = a ? argb((uint32_t) (a >> 16), (uint32_t) (r / a), (uint32_t) (g / a), (uint32_t) (b / a)) : 0;
        }
    }
}

static bool inside(size_t size, uint32_t at, uint32_t count, uint32_t each) {
    return (uint64_t) at + (uint64_t) count * each <= size;
}

bool art_relief_valid(const struct ArtRelief* r) {
    return r->width > 0 && r->height > 0 && r->unitsPerPixel >= .5f && r->unitsPerPixel <= 1000.f &&
           fabsf(r->x) <= 65536.f && fabsf(r->z) <= 65536.f && r->yMin <= r->yMax &&
           r->vertCount <= 0x2000 && r->polyCount <= 0x4000 && r->waterCount <= 256 &&
           inside(r->size, r->verts, r->vertCount, 6) && inside(r->size, r->polys, r->polyCount, 16) &&
           inside(r->size, r->water, r->waterCount, 16) && r->types <= r->size;
}

#define NO_FLOOR (-1e9f)
#define EDGE_DROP 26.f /* a step this high gets a dark line */

static float clampf(float v, float lo, float hi) { return v < lo ? lo : v > hi ? hi : v; }

bool art_relief(const struct ArtRelief* r, uint32_t* out) {
    /* drawn at twice the size, then each pixel averages four */
    int w = r->width * 2, h = r->height * 2;
    float upp = r->unitsPerPixel / 2.f;
    size_t n = (size_t) w * (size_t) h;
    float* top = malloc(n * sizeof(float));
    uint8_t* rgb = calloc(n, 3);
    if (!top || !rgb) {
        free(top);
        free(rgb);
        return false;
    }
    for (size_t i = 0; i < n; i++) top[i] = NO_FLOOR;

    float lowest = 1e9f, highest = -1e9f;
    for (uint32_t i = 0; i < r->polyCount; i++) {
        const uint8_t* p = r->data + r->polys + i * 16u;
        float v[3][3]; /* pixel x, height, pixel y */
        bool ok = true;
        for (int k = 0; k < 3; k++) {
            uint32_t number = be16(p + 2 + k * 2) & 0x1FFFu;
            if (number >= r->vertCount) { ok = false; break; }
            const uint8_t* q = r->data + r->verts + number * 6u;
            v[k][0] = ((float) bes16(q) - r->x) / upp;
            v[k][1] = (float) bes16(q + 2);
            v[k][2] = ((float) bes16(q + 4) - r->z) / upp;
        }
        float nx = (float) bes16(p + 8) / 32767.f, ny = (float) bes16(p + 10) / 32767.f, nz = (float) bes16(p + 12) / 32767.f;
        if (!ok || ny < .02f) continue; /* walls and ceilings */
        float area = (v[1][2] - v[2][2]) * (v[0][0] - v[2][0]) + (v[2][0] - v[1][0]) * (v[0][2] - v[2][2]);
        if (fabsf(area) < 1e-6f) continue;

        uint32_t type = be16(p);
        uint32_t at = r->types + type * 8u;
        uint32_t material = at + 8u <= r->size ? be32(r->data + at + 4) & 15u : 0;
        float light = .5f + .62f * clampf(-.4498f * nx + .7997f * ny - .3998f * nz, 0.f, 1.f);
        float color[3];
        for (int k = 0; k < 3; k++) {
            static const float SLOPE[3] = {92.f, 74.f, 54.f};
            color[k] = (float) r->colors[material][k];
            if (ny < .6f) color[k] = color[k] * .55f + SLOPE[k] * .35f; /* cliffs */
            color[k] *= light;
        }

        float minX = fminf(v[0][0], fminf(v[1][0], v[2][0])), maxX = fmaxf(v[0][0], fmaxf(v[1][0], v[2][0]));
        float minY = fminf(v[0][2], fminf(v[1][2], v[2][2])), maxY = fmaxf(v[0][2], fmaxf(v[1][2], v[2][2]));
        int x0 = (int) clampf(floorf(minX), 0.f, (float) w), x1 = (int) clampf(ceilf(maxX) + 1.f, 0.f, (float) w);
        int y0 = (int) clampf(floorf(minY), 0.f, (float) h), y1 = (int) clampf(ceilf(maxY) + 1.f, 0.f, (float) h);
        float ax = (v[1][2] - v[2][2]) / area, ay = (v[2][0] - v[1][0]) / area;
        float bx = (v[2][2] - v[0][2]) / area, by = (v[0][0] - v[2][0]) / area;
        uint8_t paint[3];
        for (int k = 0; k < 3; k++) paint[k] = (uint8_t) clampf(color[k], 0.f, 255.f);
        float weight[3][2] = {{ax, ay}, {bx, by}, {-ax - bx, -ay - by}};
        float rise = weight[0][0] * v[0][1] + weight[1][0] * v[1][1] + weight[2][0] * v[2][1]; /* height per pixel along x */
        for (int y = y0; y < y1; y++) {
            float dy = (float) y + .5f - v[2][2];
            /* the part of this line inside the triangle: where all three weights are 0 or more */
            float from = (float) x0, to = (float) x1;
            for (int k = 0; k < 3; k++) {
                float at0 = weight[k][1] * dy + (k == 2 ? 1.f : 0.f) + weight[k][0] * (.5f - v[2][0]) + 1e-5f, step = weight[k][0];
                if (fabsf(step) < 1e-9f) {
                    if (at0 < 0.f) to = from;
                } else if (step > 0.f) {
                    from = fmaxf(from, ceilf(-at0 / step));
                } else {
                    to = fminf(to, floorf(-at0 / step) + 1.f);
                }
            }
            if (to <= from) continue;
            int xa = (int) from, xb = (int) to;
            float dx = (float) xa + .5f - v[2][0];
            float height = (weight[0][0] * dx + weight[0][1] * dy) * v[0][1] + (weight[1][0] * dx + weight[1][1] * dy) * v[1][1] +
                           (weight[2][0] * dx + weight[2][1] * dy + 1.f) * v[2][1];
            size_t o = (size_t) y * (size_t) w + (size_t) xa;
            for (int x = xa; x < xb; x++, o++, height += rise) {
                if (height > r->yMax || height <= top[o]) continue;
                top[o] = height;
                memcpy(&rgb[o * 3], paint, 3);
            }
        }
    }
    for (size_t i = 0; i < n; i++) {
        if (top[i] <= NO_FLOOR || top[i] < r->yMin) continue;
        if (top[i] < lowest) lowest = top[i];
        if (top[i] > highest) highest = top[i];
    }

    for (uint32_t i = 0; i < r->waterCount; i++) {
        const uint8_t* p = r->data + r->water + i * 16u;
        float level = (float) bes16(p + 2);
        if (level > r->yMax) continue;
        float left = ((float) bes16(p) - r->x) / upp, up = ((float) bes16(p + 4) - r->z) / upp;
        int x0 = (int) clampf(left, 0.f, (float) w), x1 = (int) clampf(left + (float) bes16(p + 6) / upp, 0.f, (float) w);
        int y0 = (int) clampf(up, 0.f, (float) h), y1 = (int) clampf(up + (float) bes16(p + 8) / upp, 0.f, (float) h);
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                size_t o = (size_t) y * (size_t) w + (size_t) x;
                if (top[o] <= NO_FLOOR || top[o] >= level) continue;
                static const float WATER[3] = {54.f, 120.f, 170.f};
                for (size_t k = 0; k < 3; k++) rgb[o * 3 + k] = (uint8_t) ((float) rgb[o * 3 + k] * .35f + WATER[k] * .65f);
            }
        }
    }

    float span = highest - lowest + 1.f;
    for (int y = 0; y < r->height; y++) {
        for (int x = 0; x < r->width; x++) {
            float sum[3] = {0.f, 0.f, 0.f};
            int covered = 0;
            for (int s = 0; s < 4; s++) {
                int px = x * 2 + (s & 1), py = y * 2 + (s >> 1);
                size_t o = (size_t) py * (size_t) w + (size_t) px;
                if (top[o] <= NO_FLOOR) continue;
                float shade = top[o] < r->yMin ? .38f : .82f + .3f * clampf((top[o] - lowest) / span, 0.f, 1.f);
                float drop = top[o] + EDGE_DROP;
                if ((px > 0 && top[o - 1] > drop) || (px + 1 < w && top[o + 1] > drop) ||
                    (py > 0 && top[o - (size_t) w] > drop) || (py + 1 < h && top[o + (size_t) w] > drop)) shade *= .45f;
                for (int k = 0; k < 3; k++) sum[k] += (float) rgb[o * 3 + (size_t) k] * shade;
                covered++;
            }
            uint32_t c = 0;
            if (covered) {
                uint32_t v[3];
                for (int k = 0; k < 3; k++) v[k] = (uint32_t) clampf(sum[k] / (float) covered, 0.f, 255.f);
                c = argb((uint32_t) covered * 255u / 4u, v[0], v[1], v[2]);
            }
            out[y * r->width + x] = c;
        }
    }
    free(top);
    free(rgb);
    return true;
}
