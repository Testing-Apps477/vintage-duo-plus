package com.khumam.gbaduo.emu

import android.opengl.GLES20
import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

private const val TAG = "FrameSmoother"

/** Longest side of the small grey copy the motion is searched in. */
private const val WORK_SIDE = 400

/** Work pixels per cell of the final motion field, and of the coarse one. */
private const val CELL = 8
private const val COARSE_CELL = 16

/** The shortest gap between two frames that is smoothed, and the longest: longer is a pause, a load or a cut. */
private const val MIN_INTERVAL = 1_000_000_000L / 125
private const val MAX_INTERVAL = 1_000_000_000L / 6

private const val VERTEX = """#version 300 es
in vec2 position;
out vec2 vUv;
void main() {
    vUv = position * 0.5 + 0.5;
    gl_Position = vec4(position, 0.0, 1.0);
}
"""

// Both frames' brightness side by side (red: the older, green: the newer), at the work size; mipmapped after.
private const val LUMA = """#version 300 es
precision highp float;
uniform sampler2D uA;
uniform sampler2D uB;
in vec2 vUv;
out vec4 o;
float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }
void main() {
    o = vec4(luma(texture(uA, vUv).rgb), luma(texture(uB, vUv).rgb), 0.0, 1.0);
}
"""

// Motion in a field texel: half the move from the older frame to the newer, in work pixels at 1/16 pixel steps,
// x in red+green and y in blue+alpha (high and low 6 bits), so plain RGBA8 targets work on every GPU.
private const val CODEC = """
vec4 encodeH(vec2 h) {
    vec2 v = clamp(floor(h * 16.0 + 0.5) + 2048.0, 0.0, 4095.0);
    vec2 hi = floor(v / 64.0);
    vec2 lo = v - hi * 64.0;
    return vec4(hi.x, lo.x, hi.y, lo.y) / 255.0;
}
vec2 decodeH(vec4 e) {
    e = floor(e * 255.0 + 0.5);
    return (vec2(e.r * 64.0 + e.g, e.b * 64.0 + e.a) - 2048.0) / 16.0;
}
"""

// One search step for one cell: tries half-moves h around each predictor (the coarser field's guesses nearby, or
// none) and keeps the one where the older frame at p - h best matches the newer one at p + h over a small window.
private const val SEARCH = """#version 300 es
precision highp float;
uniform sampler2D uLuma;
uniform sampler2D uPrev;
uniform vec2 uWork;
uniform float uLod;
uniform float uStep;
uniform int uRadius;
uniform int uWindow;
uniform float uSpacing;
uniform float uCell;
uniform float uPrevCell;
uniform ivec2 uPrevSize;
uniform int uGuesses;
out vec4 o;
""" + CODEC + """
vec2 prevAt(ivec2 c) {
    return decodeH(texelFetch(uPrev, clamp(c, ivec2(0), uPrevSize - 1), 0));
}
float cost(vec2 center, vec2 h) {
    float sad = 0.0;
    float half_ = float(uWindow - 1) * 0.5;
    for (int j = 0; j < uWindow; j++) {
        for (int i = 0; i < uWindow; i++) {
            vec2 q = center + (vec2(float(i), float(j)) - half_) * uSpacing;
            float a = textureLod(uLuma, (q - h) / uWork, uLod).r;
            float b = textureLod(uLuma, (q + h) / uWork, uLod).g;
            sad += abs(a - b);
        }
    }
    return sad / float(uWindow * uWindow);
}
void main() {
    ivec2 cell = ivec2(gl_FragCoord.xy);
    vec2 center = (vec2(cell) + 0.5) * uCell;
    vec2 guesses[6];
    int count = 1;
    guesses[0] = vec2(0.0);
    vec2 anchor = vec2(0.0);
    if (uGuesses > 1) {
        // The coarser field's guess here first (then, when asked, its four neighbours': an edge between two
        // movements can take either side's).
        ivec2 p = ivec2(center / uPrevCell);
        anchor = prevAt(p);
        guesses[1] = anchor;
        guesses[2] = prevAt(p + ivec2(1, 0));
        guesses[3] = prevAt(p - ivec2(1, 0));
        guesses[4] = prevAt(p + ivec2(0, 1));
        guesses[5] = prevAt(p - ivec2(0, 1));
        count = min(uGuesses, 6);
    }
    float best = 1e9;
    vec2 bestH = vec2(0.0);
    for (int g = 0; g < count; g++) {
        for (int dy = -uRadius; dy <= uRadius; dy++) {
            for (int dx = -uRadius; dx <= uRadius; dx++) {
                vec2 h = guesses[g] + vec2(float(dx), float(dy)) * uStep;
                // A slight pull toward the coarser guess (or no move): flat areas, which match anywhere, stay put.
                float c = cost(center, h) + 0.0006 * length(h - anchor);
                if (c < best) { best = c; bestH = h; }
            }
        }
    }
    o = encodeH(bestH);
}
"""

// Vector median of the 3x3 neighbourhood: one stray match in a field of agreeing ones is dropped.
private const val MEDIAN = """#version 300 es
precision highp float;
uniform sampler2D uField;
uniform ivec2 uSize;
out vec4 o;
""" + CODEC + """
void main() {
    ivec2 cell = ivec2(gl_FragCoord.xy);
    vec2 v[9];
    int n = 0;
    for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {
        v[n++] = decodeH(texelFetch(uField, clamp(cell + ivec2(i, j), ivec2(0), uSize - 1), 0));
    }
    float best = 1e9;
    vec2 pick = v[4];
    for (int a = 0; a < 9; a++) {
        float d = 0.0;
        for (int b = 0; b < 9; b++) d += length(v[a] - v[b]);
        if (d < best) { best = d; pick = v[a]; }
    }
    o = encodeH(pick);
}
"""

// Per pixel of the work-size picture: which motion it really has, out of its block's, the neighbouring blocks' and
// none, judged on a small patch (a single pixel matches something wrong by chance too often). A HUD over a moving
// background, or the edge of a character, gets its own motion here instead of its block's.
private const val REFINE = """#version 300 es
precision highp float;
uniform sampler2D uLuma;
uniform sampler2D uField;
uniform ivec2 uSize;
uniform vec2 uWork;
uniform float uCell;
out vec4 o;
""" + CODEC + """
vec2 at(ivec2 c) { return decodeH(texelFetch(uField, clamp(c, ivec2(0), uSize - 1), 0)); }
float cost(vec2 q, vec2 h) {
    float sad = 0.0;
    for (int j = -1; j <= 1; j++) {
        for (int i = -1; i <= 1; i++) {
            vec2 p = q + vec2(float(i), float(j));
            sad += abs(textureLod(uLuma, (p - h) / uWork, 0.0).r - textureLod(uLuma, (p + h) / uWork, 0.0).g);
        }
    }
    return sad / 9.0;
}
void main() {
    vec2 q = gl_FragCoord.xy;
    vec2 f = q / uCell - 0.5;
    ivec2 i = ivec2(floor(f));
    vec2 r = f - floor(f);
    ivec2 c = ivec2(floor(q / uCell));
    vec2 guesses[6];
    guesses[0] = mix(mix(at(i), at(i + ivec2(1, 0)), r.x), mix(at(i + ivec2(0, 1)), at(i + ivec2(1, 1)), r.x), r.y);
    guesses[1] = at(c);
    guesses[2] = at(c + ivec2(1, 0));
    guesses[3] = at(c - ivec2(1, 0));
    guesses[4] = at(c + ivec2(0, 1));
    guesses[5] = at(c - ivec2(0, 1));
    // Standing still has to lose by a little, so flat areas that match anywhere stay put.
    vec2 best = vec2(0.0);
    float bestCost = cost(q, best) - 0.004;
    for (int k = 0; k < 6; k++) {
        float e = cost(q, guesses[k]);
        if (e < bestCost) { bestCost = e; best = guesses[k]; }
    }
    o = encodeH(best);
}
"""

// The in-between picture at time uT (0: the older frame, 1: the newer): each pixel taken from where it was in the
// older frame and where it lands in the newer one along its motion. Where those disagree (something coming into
// view or going out of it, a scene cut) the nearer frame in time is taken along the motion instead of mixing two
// different things into a ghost. Outside uValidA / uValidB (the picture's own black border, or past its edge) a
// frame has nothing: the other frame is used alone there, so the border is never pulled into the picture.
private const val WARP = """#version 300 es
precision highp float;
uniform sampler2D uA;
uniform sampler2D uB;
uniform sampler2D uField;
uniform ivec2 uFieldSize;
uniform float uCell;
uniform sampler2D uRefined;
uniform ivec2 uSize;
uniform vec2 uWork;
uniform float uT;
uniform vec2 uTrust;
uniform vec4 uValidA;
uniform vec4 uValidB;
in vec2 vUv;
out vec4 o;
""" + CODEC + """
vec2 at(ivec2 c) { return decodeH(texelFetch(uField, clamp(c, ivec2(0), uFieldSize - 1), 0)); }
vec2 fieldAt(vec2 uv) {
    vec2 f = uv * uWork / uCell - 0.5;
    ivec2 i = ivec2(floor(f));
    vec2 r = f - floor(f);
    return mix(mix(at(i), at(i + ivec2(1, 0)), r.x), mix(at(i + ivec2(0, 1)), at(i + ivec2(1, 1)), r.x), r.y);
}
vec2 pixelAt(vec2 uv) { return decodeH(texelFetch(uRefined, clamp(ivec2(floor(uv * uWork)), ivec2(0), uSize - 1), 0)); }
bool inside(vec2 p, vec4 r) { return all(greaterThanEqual(p, r.xy)) && all(lessThanEqual(p, r.zw)); }
// One way the pixel could have moved: the two frames' colours along it, and how far apart they are.
float tryMove(vec2 h, inout vec4 bestA, inout vec4 bestB, float best) {
    vec2 hu = h / uWork;
    vec2 pa = vUv - 2.0 * uT * hu;
    vec2 pb = vUv + 2.0 * (1.0 - uT) * hu;
    vec4 a = texture(uA, pa);
    vec4 b = texture(uB, pb);
    bool inA = inside(pa, uValidA);
    bool inB = inside(pb, uValidB);
    float e;
    if (inA && inB) {
        vec3 d = abs(a.rgb - b.rgb);
        e = max(d.r, max(d.g, d.b));
    } else if (inB) { a = b; e = 0.05; }
    else if (inA) { b = a; e = 0.05; }
    else e = 1.0;
    if (e < best) { bestA = a; bestB = b; return e; }
    return best;
}
void main() {
    vec4 a = texture(uA, vUv);
    vec4 b = texture(uB, vUv);
    // The picture's own border stays as it is: nothing is pulled into it.
    if (!inside(vUv, uValidA) && !inside(vUv, uValidB)) { o = mix(a, b, uT); return; }
    // The field holds each thing's motion where it is halfway between the frames; at time uT it has gone a further
    // (2uT - 1) half-moves along it. Follow it back to where this pixel's content was at halfway (twice settles it).
    float along = 2.0 * uT - 1.0;
    vec2 h = fieldAt(vUv);
    h = fieldAt(vUv - along * h / uWork);
    h = fieldAt(vUv - along * h / uWork);
    vec2 back = vUv - along * h / uWork;
    ivec2 c = ivec2(floor(back * uWork / uCell));
    // Per pixel: no move (a HUD, a still edge), the smooth motion, the pixel's own refined motion, its cell's and
    // the cells' around it (the other side of an edge): whichever the two frames agree on best. A move has to beat
    // standing still by a little, so flat areas that match anywhere don't shimmer.
    float best = tryMove(vec2(0.0), a, b, 1e9) - 0.006;
    best = tryMove(h, a, b, best);
    best = tryMove(pixelAt(back), a, b, best);
    best = tryMove(at(c), a, b, best);
    best = tryMove(at(c + ivec2(1, 0)), a, b, best);
    best = tryMove(at(c - ivec2(1, 0)), a, b, best);
    best = tryMove(at(c + ivec2(0, 1)), a, b, best);
    best = tryMove(at(c - ivec2(0, 1)), a, b, best);
    best = max(best, 0.0);
    // Where even the best disagrees (something coming into view or going out of it), take the nearer frame's
    // colour along that motion rather than mixing two different things into a ghost.
    vec4 blend = mix(a, b, uT);
    vec4 near = uT < 0.5 ? a : b;
    o = mix(blend, near, smoothstep(uTrust.x, uTrust.y, best));
}
"""

/**
 * Frame smoothing: makes in-between pictures from the last two different frames the game showed, so a game drawing
 * at 20, 30 or 60 fps moves at the screen's own rate (up to 120 Hz). It works only on finished pictures, the way TV
 * motion smoothing or Lossless Scaling do: nothing in the game is touched. Motion is found on the GPU by matching
 * small blocks between the two frames (coarse to fine over a small grey copy), then each shown picture is warped
 * along it. It shows one source frame late, the price of having the next picture to move toward.
 *
 * GL thread only, on an ES 3 context. [push] each new different frame; [render] once per screen refresh.
 */
class FrameSmoother {
    private var lumaProgram = 0
    private var searchProgram = 0
    private var medianProgram = 0
    private var warpProgram = 0
    private var refineProgram = 0
    private var refined = 0             // the motion per work pixel (see REFINE), what the warp follows
    private var refinedFbo = 0
    // Where each frame's picture really is (u0, v0, u1, v1), inside any black border the game draws around it.
    private val valid = arrayOf(floatArrayOf(0f, 0f, 1f, 1f), floatArrayOf(0f, 0f, 1f, 1f))
    private var failed = false
    private var linear = 0              // a sampler: the two frames read smoothly between their pixels

    private val frames = IntArray(2)    // [0]: the older frame (A), [1]: the newer (B)
    private var frameWidth = 0
    private var frameHeight = 0
    private var have = 0                // how many of the two frames hold a picture

    private var luma = 0
    private var workWidth = 0
    private var workHeight = 0
    private val fields = IntArray(5)    // coarse, fine, finest, median (the one used), the last pair's median
    private val fieldFbos = IntArray(5)
    private var lastFieldValid = false  // [fields] 4 holds the previous pair's motion, a guess for this pair's
    private var lumaFbo = 0
    private var out = 0
    private var outFbo = 0

    private var newerAt = 0L            // when the newer frame came
    private var interval = 0L           // the gap between the two frames; 0: don't smooth between them
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    /** How sure a match must look before it is used: 0 careful (fewer warps, more plain frames) to 2 bold. */
    var strength = 1

    /** True when nothing new has come for a while (a pause, a menu): the newer frame is up and stays. */
    fun idle(now: Long): Boolean = have < 2 || now - newerAt > maxOf(interval, MIN_INTERVAL) * 2 + 150_000_000L

    /** Forget both frames: a new GL context, a size change, or smoothing turned off. */
    fun reset() {
        have = 0
        lastFieldValid = false
    }

    /** A new GL context: every object of the old one is gone. */
    fun contextLost() {
        lumaProgram = 0; searchProgram = 0; medianProgram = 0; warpProgram = 0; refineProgram = 0
        refined = 0; refinedFbo = 0
        frames.fill(0); fields.fill(0); fieldFbos.fill(0)
        luma = 0; lumaFbo = 0; out = 0; outFbo = 0; linear = 0
        locations.clear()
        frameWidth = 0; frameHeight = 0; workWidth = 0; workHeight = 0
        failed = false
        have = 0
    }

    /**
     * A new different frame ([pixels], RGBA, [width] x [height]) that the game finished at [at] (System.nanoTime).
     * Returns false when smoothing can't run here (no ES 3, a shader that won't build): show frames as they are.
     */
    fun push(pixels: ByteBuffer, width: Int, height: Int, at: Long): Boolean {
        if (failed || !setUp()) return false
        if (width != frameWidth || height != frameHeight) {
            if (!allocate(width, height)) { failed = true; return false }
        }
        // The pair is shown over the time between them: [at] comes from a steadied clock, so a 20 fps game's frames
        // are a steady 50 ms apart and a game that switches between 20 and 30 fps is followed frame by frame.
        val gap = at - newerAt
        interval = if (have >= 1 && gap in MIN_INTERVAL..MAX_INTERVAL) gap else 0L
        val older = frames[0]
        frames[0] = frames[1]
        frames[1] = older
        valid[0] = valid[1].also { valid[1] = valid[0] }
        pictureBounds(pixels, width, height, valid[1])
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, frames[1])
        pixels.clear()
        GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        newerAt = at
        have = (have + 1).coerceAtMost(2)
        if (have == 2 && interval != 0L) findMotion() else lastFieldValid = false
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        return true
    }

    /**
     * The picture to show at [now]: a texture the frame's size, or 0 when there is nothing to smooth yet (show the
     * game's own frame). The newer frame is reached one source interval after it came.
     */
    fun render(now: Long): Int {
        if (failed || have == 0) return 0
        if (have == 1 || interval == 0L) return frames[1]
        val t = ((now - newerAt).toDouble() / interval).coerceIn(0.0, 1.0).toFloat()
        if (t >= 0.999f) return frames[1]
        if (t <= 0.001f) return frames[0]
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, outFbo)
        GLES20.glViewport(0, 0, frameWidth, frameHeight)
        GLES20.glUseProgram(warpProgram)
        bind(warpProgram, "uA", 0, frames[0], smooth = true)
        bind(warpProgram, "uB", 1, frames[1], smooth = true)
        bind(warpProgram, "uField", 2, fields[3])
        cells(CELL).let { (w, h) -> GLES20.glUniform2i(loc(warpProgram, "uFieldSize"), w, h) }
        GLES20.glUniform1f(loc(warpProgram, "uCell"), CELL.toFloat())
        bind(warpProgram, "uRefined", 3, refined)
        GLES20.glUniform2i(loc(warpProgram, "uSize"), workWidth, workHeight)
        GLES20.glUniform2f(loc(warpProgram, "uWork"), workWidth.toFloat(), workHeight.toFloat())
        GLES20.glUniform1f(loc(warpProgram, "uT"), t)
        valid[0].let { GLES20.glUniform4f(loc(warpProgram, "uValidA"), it[0], it[1], it[2], it[3]) }
        valid[1].let { GLES20.glUniform4f(loc(warpProgram, "uValidB"), it[0], it[1], it[2], it[3]) }
        val (low, high) = when (strength) {
            0 -> 0.04f to 0.12f
            2 -> 0.14f to 0.40f
            else -> 0.08f to 0.24f
        }
        GLES20.glUniform2f(loc(warpProgram, "uTrust"), low, high)
        draw(warpProgram)
        unbindSamplers()
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        return out
    }

    private fun findMotion() {
        // Keep the last pair's motion: things in a game mostly keep moving the way they were, so it is the first guess.
        fields[3] = fields[4].also { fields[4] = fields[3] }
        fieldFbos[3] = fieldFbos[4].also { fieldFbos[4] = fieldFbos[3] }
        // The two frames' brightness at the work size, and its smaller copies.
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, lumaFbo)
        GLES20.glViewport(0, 0, workWidth, workHeight)
        GLES20.glUseProgram(lumaProgram)
        bind(lumaProgram, "uA", 0, frames[0], smooth = true)
        bind(lumaProgram, "uB", 1, frames[1], smooth = true)
        draw(lumaProgram)
        unbindSamplers()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, luma)
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)

        // Coarse: 1/8 size, half-moves up to 32 work pixels. Then at 1/2 size around those guesses, then at full size
        // in half-pixel steps, then a median to drop strays.
        // Kept light: this runs in the same screen refresh as a picture, and a slow one would drop that refresh.
        // The coarse search tries around no motion and around the last pair's motion, so a camera that keeps turning
        // fast is followed even past the coarse step's reach.
        if (lastFieldValid) search(0, COARSE_CELL, lod = 3f, step = 8f, radius = 4, window = 4, spacing = 8f, prev = 4, prevCell = CELL, guesses = 2)
        else search(0, COARSE_CELL, lod = 3f, step = 8f, radius = 4, window = 4, spacing = 8f, prev = -1, prevCell = 1, guesses = 1)
        search(1, CELL, lod = 1f, step = 2f, radius = 2, window = 5, spacing = 2f, prev = 0, prevCell = COARSE_CELL, guesses = 6)
        search(2, CELL, lod = 0f, step = 0.5f, radius = 2, window = 6, spacing = 1.25f, prev = 1, prevCell = CELL, guesses = 2)
        val (w, h) = cells(CELL)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fieldFbos[3])
        GLES20.glViewport(0, 0, w, h)
        GLES20.glUseProgram(medianProgram)
        bind(medianProgram, "uField", 0, fields[2])
        GLES20.glUniform2i(loc(medianProgram, "uSize"), w, h)
        draw(medianProgram)
        lastFieldValid = true

        // Each work pixel picks its own motion from its block's and the blocks' around.
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, refinedFbo)
        GLES20.glViewport(0, 0, workWidth, workHeight)
        GLES20.glUseProgram(refineProgram)
        bind(refineProgram, "uLuma", 0, luma)
        bind(refineProgram, "uField", 1, fields[3])
        GLES20.glUniform2i(loc(refineProgram, "uSize"), w, h)
        GLES20.glUniform2f(loc(refineProgram, "uWork"), workWidth.toFloat(), workHeight.toFloat())
        GLES20.glUniform1f(loc(refineProgram, "uCell"), CELL.toFloat())
        draw(refineProgram)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    private fun search(
        target: Int, cell: Int, lod: Float, step: Float, radius: Int, window: Int, spacing: Float, prev: Int, prevCell: Int,
        guesses: Int,
    ) {
        val (w, h) = cells(cell)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fieldFbos[target])
        GLES20.glViewport(0, 0, w, h)
        val p = searchProgram
        GLES20.glUseProgram(p)
        bind(p, "uLuma", 0, luma)
        bind(p, "uPrev", 1, if (prev >= 0) fields[prev] else fields[2])
        GLES20.glUniform2f(loc(p, "uWork"), workWidth.toFloat(), workHeight.toFloat())
        GLES20.glUniform1f(loc(p, "uLod"), lod)
        GLES20.glUniform1f(loc(p, "uStep"), step)
        GLES20.glUniform1i(loc(p, "uRadius"), radius)
        GLES20.glUniform1i(loc(p, "uWindow"), window)
        GLES20.glUniform1f(loc(p, "uSpacing"), spacing)
        GLES20.glUniform1f(loc(p, "uCell"), cell.toFloat())
        GLES20.glUniform1f(loc(p, "uPrevCell"), prevCell.toFloat())
        val (pw, ph) = cells(prevCell)
        GLES20.glUniform2i(loc(p, "uPrevSize"), pw, ph)
        GLES20.glUniform1i(loc(p, "uGuesses"), if (prev >= 0) guesses else 1)
        draw(p)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    /**
     * Where the picture really is in [pixels]: many games (the N64's most of all) draw a black border of a few rows or
     * columns around it. Into [out] as texture coordinates; the whole frame when it is dark all over (a fade).
     */
    private fun pictureBounds(pixels: ByteBuffer, width: Int, height: Int, out: FloatArray) {
        fun dark(x: Int, y: Int): Boolean {
            val i = (y * width + x) * 4
            return (pixels.get(i).toInt() and 0xFF) + (pixels.get(i + 1).toInt() and 0xFF) + (pixels.get(i + 2).toInt() and 0xFF) < 24
        }
        fun rowDark(y: Int) = (0 until width step 3).all { dark(it, y) }
        fun columnDark(x: Int) = (0 until height step 3).all { dark(x, it) }
        val most = 0.125
        var top = 0
        while (top < height * most && rowDark(top)) top++
        var bottom = height - 1
        while (bottom > height * (1 - most) && rowDark(bottom)) bottom--
        var left = 0
        while (left < width * most && columnDark(left)) left++
        var right = width - 1
        while (right > width * (1 - most) && columnDark(right)) right--
        if (top >= height * most || left >= width * most) { top = 0; left = 0; bottom = height - 1; right = width - 1 }
        out[0] = (left + 0.5f) / width
        out[1] = (top + 0.5f) / height
        out[2] = (right + 0.5f) / width
        out[3] = (bottom + 0.5f) / height
    }

    private fun cells(cell: Int): Pair<Int, Int> =
        ((workWidth + cell - 1) / cell).coerceAtLeast(1) to ((workHeight + cell - 1) / cell).coerceAtLeast(1)

    private fun setUp(): Boolean {
        if (warpProgram != 0) return true
        lumaProgram = build(LUMA, "luma")
        searchProgram = build(SEARCH, "search")
        medianProgram = build(MEDIAN, "median")
        warpProgram = build(WARP, "warp")
        refineProgram = build(REFINE, "refine")
        val samplers = IntArray(1)
        GLES30.glGenSamplers(1, samplers, 0)
        linear = samplers[0]
        GLES30.glSamplerParameteri(linear, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES30.glSamplerParameteri(linear, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES30.glSamplerParameteri(linear, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES30.glSamplerParameteri(linear, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        if (lumaProgram == 0 || searchProgram == 0 || medianProgram == 0 || warpProgram == 0 || refineProgram == 0) {
            failed = true
            warpProgram = 0
            return false
        }
        return true
    }

    private fun allocate(width: Int, height: Int): Boolean {
        release()
        frameWidth = width
        frameHeight = height
        val scale = maxOf(1, (maxOf(width, height) + WORK_SIDE - 1) / WORK_SIDE)
        workWidth = (width / scale).coerceAtLeast(16)
        workHeight = (height / scale).coerceAtLeast(16)

        val ids = IntArray(10)
        GLES20.glGenTextures(10, ids, 0)
        frames[0] = ids[0]; frames[1] = ids[1]; luma = ids[2]; out = ids[3]
        for (k in 0 until 5) fields[k] = ids[4 + k]
        refined = ids[9]
        texture(refined, GLES30.GL_RGBA8, GLES20.GL_RGBA, workWidth, workHeight, GLES20.GL_NEAREST)
        // Nearest, like the game's own texture, since either frame may be shown as it is; the warp reads them through [linear].
        for (f in frames) texture(f, GLES30.GL_RGBA8, GLES20.GL_RGBA, width, height, GLES20.GL_NEAREST)
        texture(out, GLES30.GL_RGBA8, GLES20.GL_RGBA, width, height, GLES20.GL_NEAREST)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, luma)
        GLES30.glTexStorage2D(GLES20.GL_TEXTURE_2D, levels(workWidth, workHeight), GLES30.GL_RG8, workWidth, workHeight)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        clamp()
        for (k in 0 until 5) {
            val (w, h) = cells(if (k == 0) COARSE_CELL else CELL)
            texture(fields[k], GLES30.GL_RGBA8, GLES20.GL_RGBA, w, h, GLES20.GL_NEAREST)
        }

        val fbos = IntArray(8)
        GLES20.glGenFramebuffers(8, fbos, 0)
        lumaFbo = fbos[0]; outFbo = fbos[1]
        for (k in 0 until 5) fieldFbos[k] = fbos[2 + k]
        refinedFbo = fbos[7]
        val ok = attach(lumaFbo, luma) && attach(outFbo, out) && (0 until 5).all { attach(fieldFbos[it], fields[it]) } &&
            attach(refinedFbo, refined)
        lastFieldValid = false
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        have = 0
        if (!ok) Log.w(TAG, "Frame smoothing can't render to its textures here; it stays off")
        return ok
    }

    private fun release() {
        val textures = (intArrayOf(frames[0], frames[1], luma, out, refined) + fields).filter { it != 0 }
        if (textures.isNotEmpty()) GLES20.glDeleteTextures(textures.size, textures.toIntArray(), 0)
        val fbos = (intArrayOf(lumaFbo, outFbo, refinedFbo) + fieldFbos).filter { it != 0 }
        if (fbos.isNotEmpty()) GLES20.glDeleteFramebuffers(fbos.size, fbos.toIntArray(), 0)
        frames.fill(0); fields.fill(0); fieldFbos.fill(0)
        luma = 0; out = 0; lumaFbo = 0; outFbo = 0; refined = 0; refinedFbo = 0
    }

    private fun levels(width: Int, height: Int): Int {
        var side = maxOf(width, height)
        var n = 1
        while (side > 1 && n < 4) { side /= 2; n++ }
        return n
    }

    private fun texture(id: Int, internal: Int, format: Int, width: Int, height: Int, filter: Int) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, internal, width, height, 0, format, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, filter)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, filter)
        clamp()
    }

    private fun clamp() {
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun attach(fbo: Int, texture: Int): Boolean {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture, 0)
        return GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE
    }

    private fun bind(program: Int, name: String, unit: Int, texture: Int, smooth: Boolean = false) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        if (smooth) GLES30.glBindSampler(unit, linear)
        GLES20.glUniform1i(loc(program, name), unit)
    }

    private fun unbindSamplers() {
        GLES30.glBindSampler(0, 0)
        GLES30.glBindSampler(1, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    private val locations = HashMap<Pair<Int, String>, Int>()

    private fun loc(program: Int, name: String): Int =
        locations.getOrPut(program to name) { GLES20.glGetUniformLocation(program, name) }

    private fun draw(program: Int) {
        val position = GLES20.glGetAttribLocation(program, "position")
        GLES20.glEnableVertexAttribArray(position)
        GLES20.glVertexAttribPointer(position, 2, GLES20.GL_FLOAT, false, 0, quad)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun build(fragment: String, name: String): Int {
        val vs = compile(GLES20.GL_VERTEX_SHADER, VERTEX, name)
        val fs = compile(GLES20.GL_FRAGMENT_SHADER, fragment, name)
        if (vs == 0 || fs == 0) return 0
        val program = GLES20.glCreateProgram()
        GLES20.glAttachShader(program, vs)
        GLES20.glAttachShader(program, fs)
        GLES20.glBindAttribLocation(program, 0, "position")
        GLES20.glLinkProgram(program)
        GLES20.glDeleteShader(vs)
        GLES20.glDeleteShader(fs)
        val status = IntArray(1)
        GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Frame smoothing $name shader didn't link: " + GLES20.glGetProgramInfoLog(program))
            GLES20.glDeleteProgram(program)
            return 0
        }
        return program
    }

    private fun compile(type: Int, source: String, name: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, source)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            Log.e(TAG, "Frame smoothing $name shader didn't compile: " + GLES20.glGetShaderInfoLog(shader))
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }
}
