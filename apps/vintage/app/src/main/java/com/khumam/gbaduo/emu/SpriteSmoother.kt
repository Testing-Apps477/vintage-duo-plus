package com.khumam.gbaduo.emu

import android.opengl.GLES20
import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

private const val TAG = "SpriteSmoother"

/** Below this share of the picture changed (a cursor, a bar), a pair of frames is shown as it is, not smoothed (see push). */

/** Frame pixels per block of the fine motion search, and of the coarse one. */
private const val CELL = 8
private const val COARSE_CELL = 16

/** GL_EXT_disjoint_timer_query's names (not in GLES30). */
private const val TIME_ELAPSED = 0x88BF
private const val GPU_DISJOINT = 0x8FBB

/** The shortest gap between two frames that is smoothed, and the longest: longer is a pause, a load or a cut. */
private const val MIN_INTERVAL = 1_000_000_000L / 125
private const val MAX_INTERVAL = 1_000_000_000L / 6
// Frames kept in hand, and the most playback ever runs behind the newest (a 15 fps step).
private const val SLOTS = 4
private const val MAX_DELAY = 1_000_000_000L / 15

private const val VERTEX = """#version 300 es
in vec2 position;
void main() {
    gl_Position = vec4(position, 0.0, 1.0);
}
"""

// A move in a field texel, in frame pixels at 1/16 pixel steps (here always whole pixels), x in red+green and y in
// blue+alpha (high and low 6 bits), so plain RGBA8 targets work on every GPU.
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

// Half or quarter the size: each texel the average of a 2x2 square of the bigger picture.
private const val DOWN = """#version 300 es
precision highp float;
precision highp int;
uniform highp sampler2D uSrc;
uniform ivec2 uSrcSize;
out vec4 o;
void main() {
    ivec2 p = ivec2(gl_FragCoord.xy) * 2;
    ivec2 m = uSrcSize - 1;
    vec3 s = texelFetch(uSrc, min(p, m), 0).rgb + texelFetch(uSrc, min(p + ivec2(1, 0), m), 0).rgb +
        texelFetch(uSrc, min(p + ivec2(0, 1), m), 0).rgb + texelFetch(uSrc, min(p + ivec2(1, 1), m), 0).rgb;
    o = vec4(s * 0.25, 1.0);
}
"""

// The block search's shared part. Each block of uFrom (4x4 samples, uStride apart, on a picture uScale times smaller
// than the frame: quarter, half or full size) is matched against uTo at whole-pixel moves of that picture, and the
// best is kept. The block's own samples are read once; samples that land past the edge of uTo (part of a block
// scrolled out) don't count, and at least half must be in. A slight pull toward the last pair's move settles ties
// (flat colour, repeating tiles) the way the picture was already moving. Moves are stored in frame pixels.
private const val BLOCK = """#version 300 es
precision highp float;
precision highp int;
uniform highp sampler2D uFrom;
uniform highp sampler2D uTo;
uniform ivec2 uSize;
uniform int uStride;
uniform float uScale;
uniform highp sampler2D uGuess;
uniform ivec2 uGuessSize;
uniform float uGuessCell;
uniform highp sampler2D uLast;
uniform ivec2 uLastSize;
uniform int uUseLast;
out vec4 o;
""" + CODEC + """
float differ(vec3 a, vec3 b) { vec3 d = abs(a - b); return max(d.r, max(d.g, d.b)); }
vec3 a[16];
ivec2 sp[16];
vec2 anchor;
float best;
vec2 pick;
void load(ivec2 origin) {
    for (int k = 0; k < 16; k++) {
        sp[k] = min(origin + ivec2(k % 4, k / 4) * uStride, uSize - 1);
        a[k] = texelFetch(uFrom, sp[k], 0).rgb;
    }
}
float cost(ivec2 v) {
    float sum = 0.0;
    float used = 0.0;
    for (int k = 0; k < 16; k++) {
        ivec2 q = sp[k] + v;
        float w = float(all(greaterThanEqual(q, ivec2(0))) && all(lessThan(q, uSize)));
        sum += w * differ(a[k], texelFetch(uTo, clamp(q, ivec2(0), uSize - 1), 0).rgb);
        used += w;
    }
    return used >= 8.0 ? sum / used : 1.0;
}
void consider(vec2 h) {
    float c = cost(ivec2(h)) + 0.0004 * length(h * uScale - anchor);
    if (c < best) { best = c; pick = h; }
}
void around(vec2 g) {
    for (int dy = -1; dy <= 1; dy++) {
        for (int dx = -1; dx <= 1; dx++) consider(g + vec2(float(dx), float(dy)));
    }
}
// A field's move at the frame point x (in frame pixels), as a whole move of this picture.
vec2 guessAt(vec2 x) {
    ivec2 c = clamp(ivec2(x / uGuessCell), ivec2(0), uGuessSize - 1);
    return floor(decodeH(texelFetch(uGuess, c, 0)) / uScale + 0.5);
}
vec2 lastAt(vec2 x) {
    ivec2 c = clamp(ivec2(x / ${CELL}.0), ivec2(0), uLastSize - 1);
    return decodeH(texelFetch(uLast, c, 0));
}
void begin(out vec2 centre) {
    ivec2 origin = ivec2(gl_FragCoord.xy) * 4 * uStride;
    load(origin);
    centre = (vec2(origin) + 2.0 * float(uStride)) * uScale;
    anchor = uUseLast == 1 ? lastAt(centre) : vec2(0.0);
    best = 1e9;
    pick = vec2(0.0);
}
"""

// Quarter size, 16-pixel blocks: every move up to 4 quarter pixels (16 frame pixels) around no move, and around the
// last pair's move (a fast scroll keeps going).
private const val COARSE = BLOCK + """
void main() {
    vec2 centre;
    begin(centre);
    for (int dy = -4; dy <= 4; dy++) {
        for (int dx = -4; dx <= 4; dx++) consider(vec2(float(dx), float(dy)));
    }
    if (uUseLast == 1) {
        vec2 l = floor(anchor / uScale + 0.5);
        if (any(greaterThan(abs(l), vec2(3.0)))) around(l);
    }
    o = encodeH(pick * uScale);
}
"""

// Full size, 8-pixel blocks (4x4 samples 2 pixels apart): every whole pixel up to two around the coarse move here and
// its four neighbours' (a quarter-size move is only good to a few pixels), and up to one around the last pair's move
// and no move (a sprite on a scrolling background, the HUD). Repeated guesses are tried once. (Every loop has a fixed
// count so the GPU's compiler can unroll it: loops bounded by uniforms ran many times slower on phones.)
private const val FINE = BLOCK + """
void main() {
    vec2 centre;
    begin(centre);
    float s = uGuessCell;
    vec2 g[7];
    g[0] = guessAt(centre);
    g[1] = guessAt(centre + vec2(s, 0.0));
    g[2] = guessAt(centre - vec2(s, 0.0));
    g[3] = guessAt(centre + vec2(0.0, s));
    g[4] = guessAt(centre - vec2(0.0, s));
    g[5] = uUseLast == 1 ? floor(anchor + 0.5) : g[0];
    g[6] = vec2(0.0);
    for (int k = 0; k < 7; k++) {
        bool seen = false;
        for (int j = 0; j < 7; j++) seen = seen || (j < k && g[j] == g[k]);
        if (seen) continue;
        int r = k < 5 ? 2 : 1;
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                if (max(abs(dx), abs(dy)) <= r) consider(g[k] + vec2(float(dx), float(dy)));
            }
        }
    }
    o = encodeH(pick);
}
"""

// Each pixel's own move: its block's, or one of the eight blocks' around it (a sprite's edge sits in a block that
// mostly holds the background), or none (the HUD), whichever its 3x3 patch matches best. Its block's wins a tie, and
// an exact match with it is kept without trying the others. The pixel's own patch is read once, and a move the blocks
// share is tried once.
private const val REFINE = """#version 300 es
precision highp float;
precision highp int;
uniform highp sampler2D uFrom;
uniform highp sampler2D uTo;
uniform highp sampler2D uField;
uniform ivec2 uSize;
uniform ivec2 uFieldSize;
out vec4 o;
""" + CODEC + """
float differ(vec3 a, vec3 b) { vec3 d = abs(a - b); return max(d.r, max(d.g, d.b)); }
vec3 a[9];
ivec2 sp[9];
// A pixel near the edge whose move takes it out of the picture can't be checked: no cost, so its block's move stands.
float cost(ivec2 v) {
    float sum = 0.0;
    float used = 0.0;
    for (int k = 0; k < 9; k++) {
        ivec2 b = sp[k] + v;
        float w = float(all(greaterThanEqual(b, ivec2(0))) && all(lessThan(b, uSize)));
        sum += w * differ(a[k], texelFetch(uTo, clamp(b, ivec2(0), uSize - 1), 0).rgb);
        used += w;
    }
    return used >= 3.0 ? sum / used : 0.0;
}
vec2 at(ivec2 c) { return decodeH(texelFetch(uField, clamp(c, ivec2(0), uFieldSize - 1), 0)); }
void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    for (int k = 0; k < 9; k++) {
        sp[k] = clamp(p + ivec2(k % 3 - 1, k / 3 - 1), ivec2(0), uSize - 1);
        a[k] = texelFetch(uFrom, sp[k], 0).rgb;
    }
    ivec2 c = p / ${CELL};
    vec2 own = at(c);
    vec2 pick = own;
    float best = cost(ivec2(own)) - 0.01;
    // An exact match stands (most pixels: their block's move is right).
    if (best > -0.01) {
        for (int k = 0; k < 9; k++) {
            vec2 h = at(c + ivec2(k % 3 - 1, k / 3 - 1));
            bool seen = h == own;
            for (int j = 0; j < 9; j++) seen = seen || (j < k && at(c + ivec2(j % 3 - 1, j / 3 - 1)) == h);
            if (seen) continue;
            float e = cost(ivec2(h));
            if (e < best) { best = e; pick = h; }
        }
        if (own != vec2(0.0) && cost(ivec2(0)) < best) pick = vec2(0.0);
    }
    o = encodeH(pick);
}
"""

// The in-between picture at time uT, pixel by pixel from one frame along a move, drawn part way along it (so a scroll
// of one pixel a frame still glides; what stands still stays exactly as it is). uF holds each older-frame pixel's move to the newer frame, uG each newer-frame pixel's move back to the older.
// A move is good when both frames show the same thing along it (a 3x3 patch, so one lucky pixel doesn't count). When
// none is (something coming into view or going out of it), a move that one frame's own motion agrees with is used
// from that frame alone. When nothing fits at all, the nearer real frame is shown as it is.
private const val SHOW = """#version 300 es
precision highp float;
precision highp int;
uniform highp sampler2D uA;
uniform highp sampler2D uB;
uniform highp sampler2D uF;
uniform highp sampler2D uG;
uniform ivec2 uSize;
uniform float uT;
uniform float uTrust;
out vec4 o;
""" + CODEC + """
float differ(vec3 a, vec3 b) { vec3 d = abs(a - b); return max(d.r, max(d.g, d.b)); }
ivec2 clampP(ivec2 p) { return clamp(p, ivec2(0), uSize - 1); }
bool inside(ivec2 p) { return all(greaterThanEqual(p, ivec2(0))) && all(lessThan(p, uSize)); }
vec2 f(ivec2 p) { return decodeH(texelFetch(uF, clampP(p), 0)); }
vec2 g(ivec2 p) { return decodeH(texelFetch(uG, clampP(p), 0)); }
float patchError(ivec2 a, ivec2 b) {
    float sum = 0.0;
    for (int j = -1; j <= 1; j++) {
        for (int i = -1; i <= 1; i++) {
            ivec2 d = ivec2(i, j);
            sum += differ(texelFetch(uA, clampP(a + d), 0).rgb, texelFetch(uB, clampP(b + d), 0).rgb);
        }
    }
    return sum / 9.0;
}
// The picture at x (pixel centres at .5), between its four nearest pixels: a move part way along is drawn part way.
vec3 between(highp sampler2D s, vec2 x) {
    vec2 b = x - 0.5;
    vec2 i = floor(b);
    vec2 w = b - i;
    ivec2 q = ivec2(i);
    vec3 top = mix(texelFetch(s, clampP(q), 0).rgb, texelFetch(s, clampP(q + ivec2(1, 0)), 0).rgb, w.x);
    vec3 low = mix(texelFetch(s, clampP(q + ivec2(0, 1)), 0).rgb, texelFetch(s, clampP(q + ivec2(1, 1)), 0).rgb, w.x);
    return mix(top, low, w.y);
}
void main() {
    vec2 p = gl_FragCoord.xy;
    float t = uT;
    // Follow each field back to the pixel that lands here at time t (a few rounds settle it).
    vec2 v = f(ivec2(p));
    v = f(ivec2(floor(p - t * v)));
    v = f(ivec2(floor(p - t * v)));
    vec2 u = -g(ivec2(p));
    u = -g(ivec2(floor(p + (1.0 - t) * u)));
    u = -g(ivec2(floor(p + (1.0 - t) * u)));
    vec2 backA = p - t * v;
    vec2 backB = p + (1.0 - t) * u;
    vec2 c[13];
    c[0] = vec2(0.0);
    c[1] = v;
    c[2] = u;
    c[3] = f(ivec2(p));
    c[4] = -g(ivec2(p));
    c[5] = f(ivec2(backA + vec2(3.0, 0.0)));
    c[6] = f(ivec2(backA - vec2(3.0, 0.0)));
    c[7] = f(ivec2(backA + vec2(0.0, 3.0)));
    c[8] = f(ivec2(backA - vec2(0.0, 3.0)));
    c[9] = -g(ivec2(backB + vec2(3.0, 0.0)));
    c[10] = -g(ivec2(backB - vec2(3.0, 0.0)));
    c[11] = -g(ivec2(backB + vec2(0.0, 3.0)));
    c[12] = -g(ivec2(backB - vec2(0.0, 3.0)));
    float best = 1e9;
    vec2 bestM = vec2(0.0);
    bool haveA = false;
    bool haveB = false;
    ivec2 oneA = ivec2(0);
    ivec2 oneB = ivec2(0);
    for (int k = 0; k < 13; k++) {
        vec2 m = floor(c[k] + 0.5);
        ivec2 pa = ivec2(floor(p - t * m));
        ivec2 pb = pa + ivec2(m);
        bool inA = inside(pa);
        bool inB = inside(pb);
        if (inA && inB) {
            // Standing still wins a tie (the HUD, a still background): a move has to match a little better.
            float e = patchError(pa, pb) - (k == 0 ? 0.004 : 0.0);
            if (e < best) { best = e; bestM = m; }
        }
        if (!haveA && inA && length(f(pa) - m) < 0.5) { haveA = true; oneA = pa; }
        if (!haveB && inB && length(g(pb) + m) < 0.5) { haveB = true; oneB = pb; }
    }
    vec4 colour;
    // Both frames agree along a move: the nearer one in time, part way along the move. Else the one frame
    // whose own motion leads here; else the nearer real frame as it is.
    if (best < uTrust) colour = vec4(t < 0.5 ? between(uA, p - t * bestM) : between(uB, p + (1.0 - t) * bestM), 1.0);
    else if (haveA && (t < 0.5 || !haveB)) colour = texelFetch(uA, oneA, 0);
    else if (haveB) colour = texelFetch(uB, oneB, 0);
    else colour = t < 0.5 ? texelFetch(uA, ivec2(p), 0) : texelFetch(uB, ivec2(p), 0);
    o = vec4(colour.rgb, 1.0);
}
"""

/**
 * Frame smoothing for 2D games (sprites and tiles): in-between pictures from the last two different frames, the same
 * job as [FrameSmoother] but built for how 2D games move, and kept apart from it so tuning one never changes the
 * other. A 2D game scrolls its layers and moves its sprites by whole pixels, so the motion is found in whole pixels
 * (roughly on quarter size copies, then exactly on the colour frames themselves, both ways: older to newer and back),
 * and each shown pixel comes from one real frame along a move both frames agree on, drawn part way along it: what
 * stands still (the HUD, a character the camera follows) stays exactly as it is, and nothing is stretched. Where no
 * move fits, the nearer real frame is shown as it is.
 *
 * GL thread only, on an ES 3 context. [push] each new different frame; [render] once per screen refresh.
 */
class SpriteSmoother {
    private var downProgram = 0
    private var coarseProgram = 0
    private var fineProgram = 0
    private var refineProgram = 0
    private var showProgram = 0
    private var failed = false

    // The last few different frames, oldest first, with when each came: playback runs [delay] behind the newest, so
    // each step is eased over its own real gap (an uneven game, a cursor or a bar moving in bursts, keeps its own
    // rhythm instead of being squeezed into a typical one). pixelOf[k] holds the moves between frame k-1 and k.
    private val frames = IntArray(SLOTS)
    private val frameAt = LongArray(SLOTS)
    private val pixelOf = Array(SLOTS) { IntArray(2) }
    private val pixelFbosOf = Array(SLOTS) { IntArray(2) }
    private val movesFound = BooleanArray(SLOTS)
    private var frameWidth = 0
    private var frameHeight = 0
    private var have = 0
    // Each frame's half and quarter size copies (for the coarse search), kept beside it.
    private val halves = IntArray(2)
    private val halfFbos = IntArray(2)
    private val quarters = IntArray(2)
    private val quarterFbos = IntArray(2)

    // Per direction (0: older to newer, 1: newer to older): the coarse and fine block fields, the fine field of the
    // last pair (the next pair's guess), and each pixel's own move.
    private val coarse = IntArray(2)
    private val coarseFbos = IntArray(2)
    private val fine = IntArray(2)
    private val fineFbos = IntArray(2)
    private val last = IntArray(2)
    private val lastFbos = IntArray(2)
    private var lastValid = false
    private var out = 0
    private var outFbo = 0

    private var timing = false
    private val queries = IntArray(2)
    private val pending = BooleanArray(2)

    // How far behind the newest frame playback runs: about the longer of the usual gaps, so the next frame is almost
    // always in hand before its step starts. It changes gently (playback runs a little fast or slow, never jumps).
    private var delay = 0L
    private var lastRender = 0L
    // The last few gaps between new frames: the typical one paces the in-betweens. (The last gap alone made an uneven
    // game, one that skips a frame now and then, stutter: every in-between after a long gap ran too slow.)
    private val gaps = LongArray(7)
    private var gapCount = 0
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    /** How alike both frames must be along a move before it is used: 0 careful to 2 bold. */
    var strength = 1

    /** True when nothing new has come for a while (a pause, a menu): the newer frame is up and stays. */
    fun idle(now: Long): Boolean = have < 2 || now - frameAt[have - 1] > maxOf(delay, MIN_INTERVAL) * 2 + 150_000_000L

    /** Forget both frames: a size change, a switch of mode, or smoothing turned off. */
    fun reset() {
        have = 0
        lastValid = false
        gapCount = 0
        delay = 0L
    }

    /** A new GL context: every object of the old one is gone. */
    fun contextLost() {
        downProgram = 0; coarseProgram = 0; fineProgram = 0; refineProgram = 0; showProgram = 0
        frames.fill(0)
        for (a in listOf(halves, halfFbos, quarters, quarterFbos)) a.fill(0)
        for (a in listOf(coarse, coarseFbos, fine, fineFbos, last, lastFbos)) a.fill(0)
        for (a in pixelOf + pixelFbosOf) a.fill(0)
        out = 0; outFbo = 0
        queries.fill(0); pending.fill(false); timing = false
        locations.clear()
        frameWidth = 0; frameHeight = 0
        failed = false
        have = 0
    }

    /**
     * A new different frame ([pixels], RGBA, [width] x [height]) that the game finished at [at] (a steadied clock).
     * Returns false when smoothing can't run here: show frames as they are.
     */
    fun push(pixels: ByteBuffer, width: Int, height: Int, at: Long): Boolean {
        if (failed || !setUp()) return false
        if (width != frameWidth || height != frameHeight) {
            if (!allocate(width, height)) { failed = true; return false }
        }
        if (have >= 1) {
            val gap = at - frameAt[have - 1]
            if (gap in MIN_INTERVAL..MAX_INTERVAL) gaps[gapCount++ % gaps.size] = gap
        }
        // Full: the oldest goes (playback is that far behind only after a hitch; it catches up).
        if (have == SLOTS) drop()
        val k = have
        for (a in listOf(halves, halfFbos, quarters, quarterFbos)) a[0] = a[1].also { a[1] = a[0] }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, frames[k])
        pixels.clear()
        GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        frameAt[k] = at
        have = k + 1
        withPlainState { shrink() }
        collectTimes()
        movesFound[k] = false
        if (k >= 1) {
            val timed = startTimer(0)
            withPlainState { findMotion(k) }
            endTimer(0, timed)
            movesFound[k] = true
        } else lastValid = false
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        return true
    }

    /** Forgets the oldest frame: the rest move down a place, their textures with them. */
    private fun drop() {
        if (have == 0) return
        val f = frames[0]; val at = frameAt[0]; val px = pixelOf[0]; val pf = pixelFbosOf[0]
        for (i in 0 until SLOTS - 1) {
            frames[i] = frames[i + 1]; frameAt[i] = frameAt[i + 1]; movesFound[i] = movesFound[i + 1]
            pixelOf[i] = pixelOf[i + 1]; pixelFbosOf[i] = pixelFbosOf[i + 1]
        }
        frames[SLOTS - 1] = f; frameAt[SLOTS - 1] = at; pixelOf[SLOTS - 1] = px; pixelFbosOf[SLOTS - 1] = pf
        movesFound[0] = false
        have--
    }

    /**
     * How far behind playback should run: the longer of the usual gaps (the third longest of the last seven), so a
     * game that changes in uneven steps still has the next one in hand. Never more than twice the middle gap.
     */
    private fun wantedDelay(): Long {
        val n = minOf(gapCount, gaps.size)
        if (n == 0) return 1_000_000_000L / 60
        val sorted = gaps.copyOf(n).apply { sort() }
        val middle = sorted[n / 2]
        return minOf(sorted[(n * 2) / 3], middle * 2, MAX_DELAY)
    }

    /** The picture to show at [now]: a texture the frame's size, or 0 when there is nothing to smooth yet. */
    fun render(now: Long): Int {
        if (failed || have == 0) return 0
        if (have == 1) return frames[0]
        // The delay drifts toward what the gaps ask for, at most a tenth of the time passed (playing a touch fast or
        // slow, never a jump).
        val wanted = wantedDelay()
        val step = ((now - lastRender).coerceIn(0L, 100_000_000L)) / 10
        delay = if (delay == 0L) wanted else delay + (wanted - delay).coerceIn(-step, step)
        lastRender = now
        val r = now - delay
        // Frames playback has fully passed aren't needed any more. With only the newest left it simply stays up, and
        // the delay may move freely: nothing on screen shows it.
        while (have >= 2 && r >= frameAt[1]) drop()
        if (have == 1) { delay = wanted; return frames[0] }
        // Step from frame 0 to frame 1 over their real gap; after a long one (a pause, a menu) it starts late and
        // takes [delay], so it eases in from when the new frame came instead of crawling over the whole pause.
        val end = frameAt[1]
        val begin = maxOf(frameAt[0], end - delay)
        if (r <= begin) return frames[0]
        val t = ((r - begin).toDouble() / (end - begin)).coerceIn(0.0, 1.0).toFloat()
        if (t >= 0.999f) return frames[1]
        if (t <= 0.001f) return frames[0]
        if (!movesFound[1]) return if (t < 0.5f) frames[0] else frames[1]
        collectTimes()
        val timed = startTimer(1)
        withPlainState {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, outFbo)
            GLES20.glViewport(0, 0, frameWidth, frameHeight)
            val p = showProgram
            GLES20.glUseProgram(p)
            bind(p, "uA", 0, frames[0])
            bind(p, "uB", 1, frames[1])
            bind(p, "uF", 2, pixelOf[1][0])
            bind(p, "uG", 3, pixelOf[1][1])
            GLES20.glUniform2i(loc(p, "uSize"), frameWidth, frameHeight)
            GLES20.glUniform1f(loc(p, "uT"), t)
            GLES20.glUniform1f(loc(p, "uTrust"), when (strength) { 0 -> 0.02f; 2 -> 0.08f; else -> 0.04f })
            drawQuad(p)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        }
        endTimer(1, timed)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        return out
    }

    /** The newer frame's half and quarter size copies. */
    private fun shrink() {
        val p = downProgram
        GLES20.glUseProgram(p)
        val (hw, hh) = halfSize()
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, halfFbos[1])
        GLES20.glViewport(0, 0, hw, hh)
        bind(p, "uSrc", 0, frames[have - 1])
        GLES20.glUniform2i(loc(p, "uSrcSize"), frameWidth, frameHeight)
        drawQuad(p)
        val (qw, qh) = quarterSize()
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, quarterFbos[1])
        GLES20.glViewport(0, 0, qw, qh)
        bind(p, "uSrc", 0, halves[1])
        GLES20.glUniform2i(loc(p, "uSrcSize"), hw, hh)
        drawQuad(p)
    }

    /** The moves between frame [k]-1 and frame [k] (the newest), both ways, into pixelOf[k]. */
    private fun findMotion(k: Int) {
        val guess = lastValid
        val (cw, ch) = cells(COARSE_CELL)
        val (fw, fh) = cells(CELL)
        val (qw, qh) = quarterSize()
        for (d in 0..1) {
            val from = frames[if (d == 0) k - 1 else k]
            val to = frames[if (d == 0) k else k - 1]
            // Coarse: 16-pixel blocks on the quarter size copies. Then 8-pixel blocks on the frames themselves,
            // every whole pixel around the coarse moves, the last pair's move and no move.
            block(coarseProgram, coarseFbos[d], cw, ch, quarters[d], quarters[1 - d], qw, qh, stride = 1, scale = 4f,
                guessTexture = last[d], guessW = fw, guessH = fh, guessCell = CELL, useLast = guess, lastTexture = last[d])
            block(fineProgram, fineFbos[d], fw, fh, from, to, frameWidth, frameHeight, stride = 2, scale = 1f,
                guessTexture = coarse[d], guessW = cw, guessH = ch, guessCell = COARSE_CELL, useLast = guess, lastTexture = last[d])
            // Each pixel's own move.
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, pixelFbosOf[k][d])
            GLES20.glViewport(0, 0, frameWidth, frameHeight)
            val p = refineProgram
            GLES20.glUseProgram(p)
            bind(p, "uFrom", 0, from)
            bind(p, "uTo", 1, to)
            bind(p, "uField", 2, fine[d])
            GLES20.glUniform2i(loc(p, "uSize"), frameWidth, frameHeight)
            GLES20.glUniform2i(loc(p, "uFieldSize"), fw, fh)
            drawQuad(p)
        }
        // This pair's fine fields are the next pair's guesses.
        for (d in 0..1) {
            fine[d] = last[d].also { last[d] = fine[d] }
            fineFbos[d] = lastFbos[d].also { lastFbos[d] = fineFbos[d] }
        }
        lastValid = true
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    private fun block(
        program: Int, target: Int, width: Int, height: Int, from: Int, to: Int, sizeW: Int, sizeH: Int, stride: Int,
        scale: Float, guessTexture: Int, guessW: Int, guessH: Int, guessCell: Int, useLast: Boolean, lastTexture: Int,
    ) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target)
        GLES20.glViewport(0, 0, width, height)
        val p = program
        GLES20.glUseProgram(p)
        bind(p, "uFrom", 0, from)
        bind(p, "uTo", 1, to)
        bind(p, "uGuess", 2, guessTexture)
        bind(p, "uLast", 3, lastTexture)
        val (fw, fh) = cells(CELL)
        GLES20.glUniform2i(loc(p, "uSize"), sizeW, sizeH)
        GLES20.glUniform1i(loc(p, "uStride"), stride)
        GLES20.glUniform1f(loc(p, "uScale"), scale)
        GLES20.glUniform2i(loc(p, "uGuessSize"), guessW, guessH)
        GLES20.glUniform1f(loc(p, "uGuessCell"), guessCell.toFloat())
        GLES20.glUniform2i(loc(p, "uLastSize"), fw, fh)
        GLES20.glUniform1i(loc(p, "uUseLast"), if (useLast) 1 else 0)
        drawQuad(p)
    }

    private fun halfSize(): Pair<Int, Int> = (frameWidth + 1) / 2 to (frameHeight + 1) / 2

    private fun quarterSize(): Pair<Int, Int> = halfSize().let { (w, h) -> (w + 1) / 2 to (h + 1) / 2 }

    private fun cells(cell: Int): Pair<Int, Int> =
        ((frameWidth + cell - 1) / cell).coerceAtLeast(1) to ((frameHeight + cell - 1) / cell).coerceAtLeast(1)

    private fun startTimer(k: Int): Boolean {
        if (!timing || pending[k]) return false
        GLES30.glBeginQuery(TIME_ELAPSED, queries[k])
        return true
    }

    private fun endTimer(k: Int, started: Boolean) {
        if (!started) return
        GLES30.glEndQuery(TIME_ELAPSED)
        pending[k] = true
    }

    /** Hands the overlay any GPU times that are in (never waits for one). */
    private fun collectTimes() {
        if (!timing) return
        val value = IntArray(1)
        for (k in 0..1) {
            if (!pending[k]) continue
            GLES30.glGetQueryObjectuiv(queries[k], GLES30.GL_QUERY_RESULT_AVAILABLE, value, 0)
            if (value[0] == 0) continue
            GLES30.glGetQueryObjectuiv(queries[k], GLES30.GL_QUERY_RESULT, value, 0)
            pending[k] = false
            val disjoint = IntArray(1)
            GLES20.glGetIntegerv(GPU_DISJOINT, disjoint, 0)
            if (disjoint[0] != 0) continue
            val nanos = value[0].toLong() and 0xFFFFFFFFL
            if (k == 0) FrameStats.motionGpu(nanos) else FrameStats.pictureGpu(nanos)
        }
    }

    /** Runs [block] with blending and the scissor off (the screen's drawing may leave them on), then puts them back. */
    private inline fun withPlainState(block: () -> Unit) {
        val blend = GLES20.glIsEnabled(GLES20.GL_BLEND)
        val scissor = GLES20.glIsEnabled(GLES20.GL_SCISSOR_TEST)
        val depth = GLES20.glIsEnabled(GLES20.GL_DEPTH_TEST)
        if (blend) GLES20.glDisable(GLES20.GL_BLEND)
        if (scissor) GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        if (depth) GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        try {
            block()
        } finally {
            if (blend) GLES20.glEnable(GLES20.GL_BLEND)
            if (scissor) GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
            if (depth) GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        }
    }

    private fun setUp(): Boolean {
        if (showProgram != 0) return true
        downProgram = build(DOWN, "down")
        coarseProgram = build(COARSE, "coarse")
        fineProgram = build(FINE, "fine")
        refineProgram = build(REFINE, "refine")
        showProgram = build(SHOW, "show")
        timing = GLES20.glGetString(GLES20.GL_EXTENSIONS)?.contains("GL_EXT_disjoint_timer_query") == true
        if (timing) GLES30.glGenQueries(2, queries, 0)
        pending.fill(false)
        if (downProgram == 0 || coarseProgram == 0 || fineProgram == 0 || refineProgram == 0 || showProgram == 0) {
            failed = true
            showProgram = 0
            return false
        }
        return true
    }

    private fun allocate(width: Int, height: Int): Boolean {
        release()
        frameWidth = width
        frameHeight = height
        val (cw, ch) = cells(COARSE_CELL)
        val (fw, fh) = cells(CELL)
        val (hw, hh) = halfSize()
        val (qw, qh) = quarterSize()
        val ids = IntArray(SLOTS * 3 + 11)
        GLES20.glGenTextures(ids.size, ids, 0)
        var n = 0
        out = ids[n++]
        for (k in 0 until SLOTS) { frames[k] = ids[n++]; pixelOf[k][0] = ids[n++]; pixelOf[k][1] = ids[n++] }
        for (s in 0..1) { halves[s] = ids[n++]; quarters[s] = ids[n++] }
        for (d in 0..1) { coarse[d] = ids[n++]; fine[d] = ids[n++]; last[d] = ids[n++] }
        for (k in 0 until SLOTS) { texture(frames[k], width, height); for (d in 0..1) texture(pixelOf[k][d], width, height) }
        for (s in 0..1) { texture(halves[s], hw, hh); texture(quarters[s], qw, qh) }
        texture(out, width, height)
        for (d in 0..1) { texture(coarse[d], cw, ch); texture(fine[d], fw, fh); texture(last[d], fw, fh) }
        val fbos = IntArray(SLOTS * 2 + 11)
        GLES20.glGenFramebuffers(fbos.size, fbos, 0)
        n = 0
        outFbo = fbos[n++]
        for (k in 0 until SLOTS) for (d in 0..1) pixelFbosOf[k][d] = fbos[n++]
        for (s in 0..1) { halfFbos[s] = fbos[n++]; quarterFbos[s] = fbos[n++] }
        for (d in 0..1) { coarseFbos[d] = fbos[n++]; fineFbos[d] = fbos[n++]; lastFbos[d] = fbos[n++] }
        var ok = attach(outFbo, out)
        for (k in 0 until SLOTS) for (d in 0..1) ok = ok && attach(pixelFbosOf[k][d], pixelOf[k][d])
        for (s in 0..1) ok = ok && attach(halfFbos[s], halves[s]) && attach(quarterFbos[s], quarters[s])
        for (d in 0..1) {
            ok = ok && attach(coarseFbos[d], coarse[d]) && attach(fineFbos[d], fine[d]) && attach(lastFbos[d], last[d])
        }
        lastValid = false
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        have = 0
        if (!ok) Log.w(TAG, "2D frame smoothing can't render to its textures here; it stays off")
        return ok
    }

    private fun release() {
        val textures = (intArrayOf(out) + frames + pixelOf.flatMap { it.toList() } + halves + quarters + coarse + fine + last)
            .filter { it != 0 }
        if (textures.isNotEmpty()) GLES20.glDeleteTextures(textures.size, textures.toIntArray(), 0)
        val fbos = (intArrayOf(outFbo) + pixelFbosOf.flatMap { it.toList() } + halfFbos + quarterFbos + coarseFbos + fineFbos + lastFbos)
            .filter { it != 0 }
        if (fbos.isNotEmpty()) GLES20.glDeleteFramebuffers(fbos.size, fbos.toIntArray(), 0)
        frames.fill(0)
        for (a in listOf(halves, halfFbos, quarters, quarterFbos)) a.fill(0)
        for (a in listOf(coarse, coarseFbos, fine, fineFbos, last, lastFbos)) a.fill(0)
        for (a in pixelOf + pixelFbosOf) a.fill(0)
        out = 0; outFbo = 0
    }

    private fun texture(id: Int, width: Int, height: Int) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun attach(fbo: Int, texture: Int): Boolean {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture, 0)
        return GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE
    }

    private fun bind(program: Int, name: String, unit: Int, texture: Int) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        GLES30.glBindSampler(unit, 0)
        GLES20.glUniform1i(loc(program, name), unit)
    }

    private val locations = HashMap<Pair<Int, String>, Int>()

    private fun loc(program: Int, name: String): Int =
        locations.getOrPut(program to name) { GLES20.glGetUniformLocation(program, name) }

    private fun drawQuad(program: Int) {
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
            Log.e(TAG, "2D frame smoothing $name shader didn't link: " + GLES20.glGetProgramInfoLog(program))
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
            Log.e(TAG, "2D frame smoothing $name shader didn't compile: " + GLES20.glGetShaderInfoLog(shader))
            GLES20.glDeleteShader(shader)
            return 0
        }
        return shader
    }
}
