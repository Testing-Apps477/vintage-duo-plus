// The textured batch fragment shader for batches that read a texture with
// a replacement (src/core/hd_textures.h). The same as
// batch_textured_nearest.frag.glsl, with another place for the colour to
// come from: up to MAX_REGIONS parts of the texture page each have a
// picture of any size, and what they don't cover is read from VRAM. See
// batch_textured_nearest.frag.glsl for everything the two share; what
// differs is under "Replacement pictures" and marked in main().
//
// Structural axes and specialisation constants are the nearest template's.
//
// Bindings: pipeline layout m_hd_pipeline_layout. Set 0 is the batch set,
// set 1 the pictures, and the push constants say where they go. Palette
// texture modes only.

#version 450 core

// ---- Specialisation constants --------------------------------------
layout(constant_id =   0) const uint RESOLUTION_SCALE              = 1u;
layout(constant_id = 103) const bool DITHERING                     = false;
layout(constant_id = 104) const bool INTERLACING                   = false;
layout(constant_id = 105) const bool DITHERING_SCALED              = false;
layout(constant_id = 106) const bool TRUE_COLOR                    = false;
layout(constant_id = 107) const bool PALETTE_4_BIT                 = false;
layout(constant_id = 108) const bool PALETTE_8_BIT                 = false;
layout(constant_id = 109) const bool RAW_TEXTURE                   = false;

// ---- Interpolation qualifier macros --------------------------------
#if defined(INTERP_SAMPLE)
#  define INTERP sample
#elif defined(INTERP_CENTROID)
#  define INTERP centroid
#else
#  define INTERP
#endif

#if defined(NOPERSP)
#  define COLOR_INTERP noperspective INTERP
#else
#  define COLOR_INTERP INTERP
#endif

// ---- Batch UBO -----------------------------------------------------
// First six fields mirror the C++ BatchUBOData declaration head
// (gpu_hw.h:111) verbatim. The std140 offsets are 0..31. The trailing
// C++ struct fields between offset 32 and 51 (u_resolution_scale,
// u_true_color, u_scaled_dithering, u_dithering, u_interlacing) are
// handled on the Vulkan path via specialisation constants on every
// pipeline blob and so are not redeclared here. u_pgxp_depth at
// offset 52 and u_uv_limits at offset 56 are read at runtime; the
// explicit layout(offset = N) is the GL_ARB_enhanced_layouts core-
// since-4.40 way to skip past the spec-const-handled fields without
// redeclaring them.
layout(std140, set = 0, binding = 0) uniform BatchUBOData {
  uvec2 u_texture_window_and;
  uvec2 u_texture_window_or;
  float u_src_alpha_factor;
  float u_dst_alpha_factor;
  uint  u_interlaced_displayed_field;
  bool  u_set_mask_while_drawing;
  layout(offset = 52) uint u_pgxp_depth;
  layout(offset = 56) uint u_uv_limits;
  layout(offset = 60) uint u_render_mode;
};

// ---- VRAM atlas sampler --------------------------------------------
layout(set = 0, binding = 1) uniform sampler2D samp0;

// ---- Inputs from the batch VS --------------------------------------
// v_uv_limits is always declared - the batch VS always emits it when
// textured (post-UV_LIMITS-collapse, see batch.vert.glsl). Whether to
// consume it for clamping is a runtime branch on u_uv_limits below.
layout(location = 0) in VertexData {
  COLOR_INTERP vec4 v_col0;
  INTERP       vec2 v_tex0;
  flat         uvec4 v_texpage;
  flat         vec4 v_uv_limits;
};

// ---- Outputs -------------------------------------------------------
layout(location = 0, index = 0) out vec4 o_col0;
#if defined(DUAL_SOURCE)
layout(location = 0, index = 1) out vec4 o_col1;
#endif

// ---- Dithering matrix ----------------------------------------------
const int s_dither_values[16] = int[16](
  -4,  0, -3,  1,
   2, -2,  3, -1,
  -3,  1, -4,  0,
   3, -1,  2, -2
);

uvec3 ApplyDithering(uvec2 coord, uvec3 icol)
{
  uvec2 fc = DITHERING_SCALED
             ? (coord                      & uvec2(3u, 3u))
             : ((coord / RESOLUTION_SCALE) & uvec2(3u, 3u));
  int offset = s_dither_values[fc.y * 4u + fc.x];
  if (TRUE_COLOR)
    return uvec3(clamp(ivec3(icol) + ivec3(offset, offset, offset), 0, 255));
  else
    return uvec3(clamp((ivec3(icol) + ivec3(offset, offset, offset)) >> 3, 0, 31));
}

// ---- Texture-window helpers ----------------------------------------
uvec2 ApplyTextureWindow(uvec2 coords)
{
  uint x = (coords.x & u_texture_window_and.x) | u_texture_window_or.x;
  uint y = (coords.y & u_texture_window_and.y) | u_texture_window_or.y;
  return uvec2(x, y);
}

uvec2 ApplyUpscaledTextureWindow(uvec2 coords)
{
  uvec2 native_coords = coords / RESOLUTION_SCALE;
  uvec2 coords_offset = coords % RESOLUTION_SCALE;
  return (ApplyTextureWindow(native_coords) * RESOLUTION_SCALE) + coords_offset;
}

uvec2 FloatToIntegerCoords(vec2 coords)
{
  // 1x-resolution-scale: round to nearest texel (the +0.5 vertex offset
  // from the batch VS aligned us on a texel centre). >1x: floor, since
  // the vertex offset is pre-applied CPU-side and we want the bottom-
  // left of the upscaled cell.
  return uvec2((RESOLUTION_SCALE == 1u) ? roundEven(coords) : floor(coords));
}

uint RGBA8ToRGBA5551(vec4 v)
{
  uint r = uint(roundEven(v.r * 31.0));
  uint g = uint(roundEven(v.g * 31.0));
  uint b = uint(roundEven(v.b * 31.0));
  uint a = (v.a != 0.0) ? 1u : 0u;
  return r | (g << 5) | (b << 10) | (a << 15);
}

// ---- VRAM atlas sample ---------------------------------------------
vec4 SampleFromVRAM(uvec4 texpage, vec2 coords)
{
  const vec2  rcp_vram_size = vec2(1.0) / vec2(uvec2(1024u, 512u) * RESOLUTION_SCALE);

  bool palette = PALETTE_4_BIT || PALETTE_8_BIT;

  if (palette)
  {
    // 4-bit and 8-bit paletted: address is 4 or 2 native-texel-wide
    // packed cells in the VRAM atlas; the per-subpixel index pulls the
    // 4- or 8-bit palette entry from that cell.
    uvec2 icoord = ApplyTextureWindow(FloatToIntegerCoords(coords));
    uvec2 index_coord = icoord;
    if (PALETTE_4_BIT)
      index_coord.x /= 4u;
    else  // PALETTE_8_BIT
      index_coord.x /= 2u;

    uvec2 vicoord = uvec2(texpage.x + index_coord.x * RESOLUTION_SCALE,
                          texpage.y + index_coord.y * RESOLUTION_SCALE);

    vec4 texel       = texture(samp0, vec2(vicoord) * rcp_vram_size);
    uint vram_value  = RGBA8ToRGBA5551(texel);

    uint palette_index;
    if (PALETTE_4_BIT)
    {
      uint subpixel = icoord.x & 3u;
      palette_index = (vram_value >> (subpixel * 4u)) & 0x0Fu;
    }
    else  // PALETTE_8_BIT
    {
      uint subpixel = icoord.x & 1u;
      palette_index = (vram_value >> (subpixel * 8u)) & 0xFFu;
    }

    uvec2 palette_icoord = uvec2(texpage.z + (palette_index * RESOLUTION_SCALE),
                                 texpage.w);
    return texture(samp0, vec2(palette_icoord) * rcp_vram_size);
  }
  else
  {
    // Direct 16bpp - render-to-texture effects, upscaled VRAM coords.
    uvec2 icoord = ApplyUpscaledTextureWindow(FloatToIntegerCoords(coords));
    uvec2 direct_icoord = uvec2(texpage.x + icoord.x, texpage.y + icoord.y);
    return texture(samp0, vec2(direct_icoord) * rcp_vram_size);
  }
}

// ---- Replacement pictures ------------------------------------------
#define MAX_REGIONS 8
#define REGION_FLAGGED (1u << 24)
#define REGION_REPLACED (1u << 25)

layout(set = 1, binding = 0) uniform sampler2D hd0;
layout(set = 1, binding = 1) uniform sampler2D hd1;
layout(set = 1, binding = 2) uniform sampler2D hd2;
layout(set = 1, binding = 3) uniform sampler2D hd3;
layout(set = 1, binding = 4) uniform sampler2D hd4;
layout(set = 1, binding = 5) uniform sampler2D hd5;
layout(set = 1, binding = 6) uniform sampler2D hd6;
layout(set = 1, binding = 7) uniform sampler2D hd7;

// x: left | top << 8 | (width - 1) << 16 | (height - 1) << 24, in texels
// of the page. y: the picture's row at the top | the rows it has << 12,
// and the flags above. The columns are the picture's column at the left |
// the columns it has << 16.
layout(push_constant) uniform HDPushConstants {
  uvec2 u_regions[MAX_REGIONS];
  uint u_columns[MAX_REGIONS];
  uint u_region_count;
};

vec4 SampleHD(uint i, vec2 uv, float lod)
{
  switch (i)
  {
    case 0u: return textureLod(hd0, uv, lod);
    case 1u: return textureLod(hd1, uv, lod);
    case 2u: return textureLod(hd2, uv, lod);
    case 3u: return textureLod(hd3, uv, lod);
    case 4u: return textureLod(hd4, uv, lod);
    case 5u: return textureLod(hd5, uv, lod);
    case 6u: return textureLod(hd6, uv, lod);
    default: return textureLod(hd7, uv, lod);
  }
}

vec2 SizeHD(uint i)
{
  switch (i)
  {
    case 0u: return vec2(textureSize(hd0, 0));
    case 1u: return vec2(textureSize(hd1, 0));
    case 2u: return vec2(textureSize(hd2, 0));
    case 3u: return vec2(textureSize(hd3, 0));
    case 4u: return vec2(textureSize(hd4, 0));
    case 5u: return vec2(textureSize(hd5, 0));
    case 6u: return vec2(textureSize(hd6, 0));
    default: return vec2(textureSize(hd7, 0));
  }
}

// coords is in texels of the page, dx and dy how it changes to the next
// pixel. False: this texel has no replacement.
bool SampleReplacement(vec2 coords, vec2 dx, vec2 dy, vec4 uv_limits, out vec4 color, out bool flagged)
{
  // Texel n is [n, n + 1). At 1x the vertices are moved by half a pixel
  // instead, and n is the nearest.
  vec2 position = coords + ((RESOLUTION_SCALE == 1u) ? vec2(0.5) : vec2(0.0));
  position = clamp(position, uv_limits.xy, uv_limits.zw + vec2(0.999));

  // A texture window moves whole texels.
  vec2 texel = floor(position);
  vec2 moved = vec2(ApplyTextureWindow(uvec2(texel)));
  bool windowed = (u_texture_window_and & uvec2(0xFFu)) != uvec2(0xFFu);
  position += moved - texel;

  for (uint i = 0u; i < u_region_count; i++)
  {
    uvec2 region = u_regions[i];
    vec2 start = vec2(region.x & 0xFFu, (region.x >> 8) & 0xFFu);
    vec2 size = vec2((region.x >> 16) & 0xFFu, region.x >> 24) + vec2(1.0);
    if (any(lessThan(moved, start)) || any(greaterThanEqual(moved, start + size)))
      continue;
    if ((region.y & REGION_REPLACED) == 0u)
      return false;

    vec2 first = vec2(float(u_columns[i] & 0xFFFFu), float(region.y & 0xFFFu));
    vec2 texels = SizeHD(i);
    vec2 scale = texels / vec2(float(u_columns[i] >> 16), float((region.y >> 12) & 0xFFFu));
    vec2 sdx = dx * scale, sdy = dy * scale;
    float lod = max(0.5 * log2(max(max(dot(sdx, sdx), dot(sdy, sdy)), 1e-8)), 0.0);

    // Filtering stays inside the polygon's part of the picture, as what is
    // next to it is often another one.
    vec2 low = vec2(0.0), high = size;
    if (!windowed)
    {
      low = max(low, uv_limits.xy - start);
      high = min(high, uv_limits.zw + vec2(1.0) - start);
    }
    vec2 half_texel = min(vec2(0.5 * exp2(lod)), (high - low) * scale * 0.5);
    vec2 at = clamp((position - start + first) * scale, (low + first) * scale + half_texel,
                    (high + first) * scale - half_texel);
    color = SampleHD(i, at / texels, lod);
    flagged = (region.y & REGION_FLAGGED) != 0u;
    return true;
  }
  return false;
}

// --------------------------------------------------------------------

void main()
{
  uvec3 vertcol = uvec3(v_col0.rgb * vec3(255.0, 255.0, 255.0));

  // Before any discard or branch, which derivatives don't survive.
  vec2 native_dx = dFdx(v_tex0) / float(RESOLUTION_SCALE);
  vec2 native_dy = dFdy(v_tex0) / float(RESOLUTION_SCALE);

  // INTERLACING field discard (fixYCoord is identity on Vulkan).
  if (INTERLACING)
  {
    if ((uint(gl_FragCoord.y) & 1u) == u_interlaced_displayed_field)
      discard;
  }

  // Texture coords. Palette textures index the VRAM atlas with native-
  // resolution coords; direct-16bpp textures use upscaled coords.
  bool palette = PALETTE_4_BIT || PALETTE_8_BIT;
  vec2 coords = v_tex0;
  if (palette)
    coords /= float(RESOLUTION_SCALE);

  // The limits are always there when a replacement is (LoadVertices).
  vec4 texcol = SampleFromVRAM(v_texpage, clamp(coords, v_uv_limits.xy, v_uv_limits.zw));
  vec4 replacement;
  bool flagged;
  if (SampleReplacement(coords, native_dx, native_dy, v_uv_limits, replacement, flagged))
  {
    if (replacement.a < 0.5)
      discard;
    // The mask bit is the original texel's. Where that is not drawn at all
    // but the replacement is, its colours decide.
    bool original_drawn = any(notEqual(texcol, vec4(0.0)));
    texcol = vec4(min(replacement.rgb / replacement.a, vec3(1.0)), (original_drawn ? texcol.a >= 0.5 : flagged) ? 1.0 : 0.0);
  }
  else if (all(equal(texcol, vec4(0.0))))
  {
    // VRAM rgba 0000h is the "no draw" sentinel.
    discard;
  }
  float ialpha = 1.0;

  bool semitransparent = (texcol.a >= 0.5);

  uvec3 icolor;
  if (!TRUE_COLOR)
  {
    icolor = uvec3(texcol.rgb * vec3(255.0, 255.0, 255.0)) >> 3;
    if (!RAW_TEXTURE)
    {
      icolor = (icolor * vertcol) >> 4;
      if (DITHERING)
        icolor = ApplyDithering(uvec2(gl_FragCoord.xy), icolor);
      else
        icolor = min(icolor >> 3, uvec3(31u, 31u, 31u));
    }
  }
  else
  {
    icolor = uvec3(texcol.rgb * vec3(255.0, 255.0, 255.0));
    if (!RAW_TEXTURE)
    {
      icolor = (icolor * vertcol) >> 7;
      if (DITHERING)
        icolor = ApplyDithering(uvec2(gl_FragCoord.xy), icolor);
      else
        icolor = min(icolor, uvec3(255u, 255u, 255u));
    }
  }

  // Mask bit: textured polygons mask if either u_set_mask_while_drawing
  // is set or the texel was semitransparent.
  float oalpha = u_set_mask_while_drawing ? 1.0 : (semitransparent ? 1.0 : 0.0);

  // Premultiplied colour.
  float premultiply_alpha = (u_render_mode != 0u)
                            ? (ialpha * (semitransparent ? u_src_alpha_factor : 1.0))
                            : ialpha;

  vec3 color = TRUE_COLOR
               ? ((vec3(icolor) * premultiply_alpha) / vec3(255.0, 255.0, 255.0))
               : (floor(vec3(icolor) * premultiply_alpha) /  vec3(31.0,  31.0,  31.0));

  // Output. Textured path differs from untextured in that the
  // (u_render_mode != 0u) branch is the "TEXTURED && (u_render_mode != 0u)" branch in
  // the shadergen, which also drives the per-texel discard logic for
  // (u_render_mode == 2u) / (u_render_mode == 3u).
  if ((u_render_mode != 0u))
  {
    if (semitransparent)
    {
      o_col0 = vec4(color, oalpha);
#if defined(DUAL_SOURCE)
      o_col1 = vec4(0.0, 0.0, 0.0, u_dst_alpha_factor / ialpha);
#endif
      if ((u_render_mode == 2u))
        discard;
    }
    else
    {
      o_col0 = vec4(color, oalpha);
#if defined(DUAL_SOURCE)
      o_col1 = vec4(0.0, 0.0, 0.0, 1.0 - ialpha);
#endif
      if ((u_render_mode == 3u))
        discard;
    }
  }
  else
  {
    o_col0 = vec4(color, oalpha);
#if defined(DUAL_SOURCE)
    o_col1 = vec4(0.0, 0.0, 0.0, 1.0 - ialpha);
#endif
  }

  // gl_FragDepth: always written now. See untextured FS comment for
  // the routing notes - same shape across all 5 FS templates after
  // the PGXP_DEPTH collapse.
  gl_FragDepth = (u_pgxp_depth != 0u) ? gl_FragCoord.z : (oalpha * gl_FragCoord.z);
}
