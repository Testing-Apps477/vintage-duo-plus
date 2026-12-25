// Pictures drawn from an N64 game's own data for companion packs (gfx.texture, gfx.relief and yaz0 in script.c):
// textures in the N64's formats, stone frames cut from them, and a seen-from-above picture of a 3D area.
// No Lua and no emulator here, so the desktop harness can test it.

#ifndef GBADUO_N64_ART_H
#define GBADUO_N64_ART_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

/** Unpacks Yaz0 data ([size] bytes at [in], header included) into [out] ([outSize] bytes). False when it isn't valid. */
bool art_yaz0(const uint8_t* in, size_t size, uint8_t* out, size_t outSize);

enum ArtFormat {
    ART_RGBA32, ART_RGBA16, ART_IA16, ART_IA8, ART_IA4, ART_I8, ART_I4, ART_CI8, ART_CI4, ART_FORMATS
};

/** "rgba32", "ia8"...; -1 for anything else. */
int art_format(const char* name);
int art_bits(int format);

/** The texel [index] texels into [data] as ARGB8888; transparent past the end. [palette]: 256 RGBA5551 colours (CI only). */
uint32_t art_texel(int format, const uint8_t* data, size_t size, size_t index, const uint16_t* palette);

struct ArtFrame {
    int width, height;     /* the finished picture */
    int src[4], dst[4];    /* left, top, right, bottom borders: in the source picture, and drawn */
};

/** [in] ([w] x [h]) stretched to [f]: the corners keep their shape, the edges and the middle stretch. */
void art_frame(const uint32_t* in, int w, int h, const struct ArtFrame* f, uint32_t* out);

struct ArtRelief {
    const uint8_t* data; size_t size;   /* the scene file; the offsets below count from its start */
    uint32_t verts, vertCount;          /* s16 x, y, z */
    uint32_t polys, polyCount;          /* 16 bytes: surface type, three vertex numbers (13 bits), normal, distance */
    uint32_t types;                     /* 8 bytes each: the low 4 bits of the second word are the material */
    uint32_t water, waterCount;         /* 16 bytes: s16 x, surface y, z, x length, z length */
    float x, z, unitsPerPixel;          /* the picture's top-left, and its scale */
    float yMin, yMax;                   /* floors above yMax are left out, floors under yMin are dark */
    int width, height;
    uint8_t colors[16][3];              /* one per material */
};

/** Everything inside the file, sizes in range: call before art_relief. */
bool art_relief_valid(const struct ArtRelief* r);

/** Draws [r] from above into [out] (width x height ARGB8888, transparent where there is no floor). False without memory. */
bool art_relief(const struct ArtRelief* r, uint32_t* out);

#endif
