package com.khumam.gbaduo.emu

import android.opengl.GLES20
import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

private const val TAG = "SpriteSmoother"

/** Frame pixels per block of the fine motion search, and of the coarse one. */
private const val CELL = 8
private const val COARSE_CELL = 16

/** GL_EXT_disjoint_timer_query's names (not in GLES30). */
private const val TIME_ELAPSED = 0x88BF
private const val GPU_DISJOINT = 0x8FBB

/** The shortest gap between two frames that is smoothed, and the longest: longer is a pause, a load or a cut. */
private const val MIN_INTERVAL = 1_000_000_000L / 125
private const val MAX_INTERVAL = 1_000_000_000L / 6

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

// Where each block of uFrom went in uTo, in whole pixels, judged on the full-size colour picture (a 2D game's pixels
// are exact, so a right move matches them exactly). Tries a grid of moves (uRadius steps of uStep) around each guess:
// no move; with uGuesses > 1 also the coarser field's move here and its four neighbours'; and the last pair of frames'
// move here (uUseLast). A slight pull toward the first guess settles ties (flat colour, repeating tiles) the way the
// picture was already moving instead of anywhere that happens to match.
private const val SEARCH = """#version 300 es
precision highp float;
precision highp int;
uniform highp sampler2D uFrom;
uniform highp sampler2D uTo;
uniform ivec2 uSize;
uniform int uCell;
uniform int uSamples;
uniform int uStride;
uniform highp sampler2D uCoarse;
uniform ivec2 uCoarseSize;
uniform int uCoarseCell;
uniform int uGuesses;
uniform highp sampler2D uLast;
uniform ivec2 uLastSize;
uniform int uUseLast;
uniform int uRadius;
uniform float uStep;
out vec4 o;
""" + CODEC + """
float differ(vec3 a, vec3 b) { vec3 d = abs(a - b); return max(d.r, max(d.g, d.b)); }
// Samples that land past the picture's edge (part of a block scrolled out) don't count; at least half must be in.
float cost(ivec2 origin, ivec2 v) {
    float sum = 0.0;
    int used = 0;
    for (int j = 0; j < uSamples; j++) {
        for (int i = 0; i < uSamples; i++) {
            ivec2 p = min(origin + ivec2(i, j) * uStride, uSize - 1);
            ivec2 q = p + v;
            if (any(lessThan(q, ivec2(0))) || any(greaterThanEqual(q, uSize))) continue;
            sum += differ(texelFetch(uFrom, p, 0).rgb, texelFetch(uTo, q, 0).rgb);
            used++;
        }
    }
    return used * 2 >= uSamples * uSamples ? sum / float(used) : 1.0;
}
vec2 coarse(ivec2 c) { return decodeH(texelFetch(uCoarse, clamp(c, ivec2(0), uCoarseSize - 1), 0)); }
void main() {
    ivec2 cell = ivec2(gl_FragCoord.xy);
    ivec2 origin = cell * uCell;
    ivec2 centre = origin + uCell / 2;
    vec2 g[7];
    int n = 1;
    g[0] = vec2(0.0);
    if (uGuesses > 1) {
        ivec2 c = centre / uCoarseCell;
        g[1] = coarse(c);
        g[2] = coarse(c + ivec2(1, 0));
        g[3] = coarse(c - ivec2(1, 0));
        g[4] = coarse(c + ivec2(0, 1));
        g[5] = coarse(c - ivec2(0, 1));
        n = 6;
    }
    if (uUseLast == 1) {
        g[n] = decodeH(texelFetch(uLast, clamp(centre / ${CELL}, ivec2(0), uLastSize - 1), 0));
        n++;
    }
    vec2 anchor = n > 1 ? g[n > 6 ? 6 : 1] : vec2(0.0);
    float best = 1e9;
    vec2 pick = vec2(0.0);
    for (int k = 0; k < n; k++) {
        for (int dy = -uRadius; dy <= uRadius; dy++) {
            for (int dx = -uRadius; dx <= uRadius; dx++) {
                vec2 h = floor(g[k] + 0.5) + vec2(float(dx), float(dy)) * uStep;
                float c = cost(origin, ivec2(h)) + 0.0004 * length(h - anchor);
                if (c < best) { best = c; pick = h; }
            }
        }
    }
    o = encodeH(pick);
}
"""

// Each pixel's own move: its block's, or one of the eight blocks' around it (a sprite's edge sits in a block that
// mostly holds the background), or none (the HUD), whichever its 3x3 patch matches best. Its block's wins a tie.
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
// A pixel near the edge whose move takes it out of the picture can't be checked: no cost, so its block's move stands.
float cost(ivec2 p, ivec2 v) {
    float sum = 0.0;
    int used = 0;
    for (int j = -1; j <= 1; j++) {
        for (int i = -1; i <= 1; i++) {
            ivec2 a = clamp(p + ivec2(i, j), ivec2(0), uSize - 1);
            ivec2 b = a + v;
            if (any(lessThan(b, ivec2(0))) || any(greaterThanEqual(b, uSize))) continue;
            sum += differ(texelFetch(uFrom, a, 0).rgb, texelFetch(uTo, b, 0).rgb);
            used++;
        }
    }
    return used >= 3 ? sum / float(used) : 0.0;
}
vec2 at(ivec2 c) { return decodeH(texelFetch(uField, clamp(c, ivec2(0), uFieldSize - 1), 0)); }
void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    ivec2 c = p / ${CELL};
    vec2 own = at(c);
    vec2 pick = own;
    float best = cost(p, ivec2(own)) - 0.01;
    for (int j = -1; j <= 1; j++) {
        for (int i = -1; i <= 1; i++) {
            if (i == 0 && j == 0) continue;
            vec2 h = at(c + ivec2(i, j));
            float e = cost(p, ivec2(h));
            if (e < best) { best = e; pick = h; }
        }
    }
    float still = cost(p, ivec2(0));
    if (still < best) pick = vec2(0.0);
    o = encodeH(pick);
}
"""

// The in-between picture at time uT, pixel by pixel, never mixed: each pixel is taken whole from one frame along a
// move. uF holds each older-frame pixel's move to the newer frame, uG each newer-frame pixel's move back to the older.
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
    ivec2 bestA = ivec2(0);
    ivec2 bestB = ivec2(0);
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
            if (e < best) { best = e; bestA = pa; bestB = pb; }
        }
        if (!haveA && inA && length(f(pa) - m) < 0.5) { haveA = true; oneA = pa; }
        if (!haveB && inB && length(g(pb) + m) < 0.5) { haveB = true; oneB = pb; }
    }
    vec4 colour;
    // Both frames agree along a move: the nearer one in time (the same picture, whole pixels). Else the one frame
    // whose own motion leads here; else the nearer real frame as it is.
    if (best < uTrust) colour = t < 0.5 ? texelFetch(uA, bestA, 0) : texelFetch(uB, bestB, 0);
    else if (haveA && (t < 0.5 || !haveB)) colour = texelFetch(uA, oneA, 0);
    else if (haveB) colour = texelFetch(uB, oneB, 0);
    else colour = t < 0.5 ? texelFetch(uA, ivec2(p), 0) : texelFetch(uB, ivec2(p), 0);
    o = vec4(colour.rgb, 1.0);
}
"""

/**
 * Frame smoothing for 2D games (sprites and tiles): in-between pictures from the last two different frames, the same
 * job as [FrameSmoother] but built for how 2D games move, and kept apart from it so tuning one never changes the
 * other. A 2D game scrolls its layers and moves its sprites by whole pixels, and its pictures are small, so the motion
 * is searched on the full-size colour picture in whole pixels (both ways: older to newer and back), and each shown
 * pixel is taken whole from one real frame along a move both frames agree on: nothing is stretched, blurred or mixed.
 * Where no move fits, the nearer real frame is shown as it is.
 *
 * GL thread only, on an ES 3 context. [push] each new different frame; [render] once per screen refresh.
 */
class SpriteSmoother {
    private var searchProgram = 0
    private var refineProgram = 0
    private var showProgram = 0
    private var failed = false

    private val frames = IntArray(2)    // [0]: the older frame (A), [1]: the newer (B)
    private var frameWidth = 0
    private var frameHeight = 0
    private var have = 0

    // Per direction (0: older to newer, 1: newer to older): the coarse and fine block fields, the fine field of the
    // last pair (the next pair's guess), and each pixel's own move.
    private val coarse = IntArray(2)
    private val coarseFbos = IntArray(2)
    private val fine = IntArray(2)
    private val fineFbos = IntArray(2)
    private val last = IntArray(2)
    private val lastFbos = IntArray(2)
    private val pixel = IntArray(2)
    private val pixelFbos = IntArray(2)
    private var lastValid = false
    private var out = 0
    private var outFbo = 0

    private var timing = false
    private val queries = IntArray(2)
    private val pending = BooleanArray(2)

    private var newerAt = 0L
    private var interval = 0L
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    /** How alike both frames must be along a move before it is used: 0 careful to 2 bold. */
    var strength = 1

    /** True when nothing new has come for a while (a pause, a menu): the newer frame is up and stays. */
    fun idle(now: Long): Boolean = have < 2 || now - newerAt > maxOf(interval, MIN_INTERVAL) * 2 + 150_000_000L

    /** Forget both frames: a size change, a switch of mode, or smoothing turned off. */
    fun reset() {
        have = 0
        lastValid = false
    }

    /** A new GL context: every object of the old one is gone. */
    fun contextLost() {
        searchProgram = 0; refineProgram = 0; showProgram = 0
        frames.fill(0)
        for (a in listOf(coarse, coarseFbos, fine, fineFbos, last, lastFbos, pixel, pixelFbos)) a.fill(0)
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
        val gap = at - newerAt
        interval = if (have >= 1 && gap in MIN_INTERVAL..MAX_INTERVAL) gap else 0L
        frames[0] = frames[1].also { frames[1] = frames[0] }
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, frames[1])
        pixels.clear()
        GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        newerAt = at
        have = (have + 1).coerceAtMost(2)
        collectTimes()
        if (have == 2 && interval != 0L) {
            val timed = startTimer(0)
            withPlainState { findMotion() }
            endTimer(0, timed)
        } else lastValid = false
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        return true
    }

    /** The picture to show at [now]: a texture the frame's size, or 0 when there is nothing to smooth yet. */
    fun render(now: Long): Int {
        if (failed || have == 0) return 0
        if (have == 1 || interval == 0L) return frames[1]
        val t = ((now - newerAt).toDouble() / interval).coerceIn(0.0, 1.0).toFloat()
        if (t >= 0.999f) return frames[1]
        if (t <= 0.001f) return frames[0]
        collectTimes()
        val timed = startTimer(1)
        withPlainState {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, outFbo)
            GLES20.glViewport(0, 0, frameWidth, frameHeight)
            val p = showProgram
            GLES20.glUseProgram(p)
            bind(p, "uA", 0, frames[0])
            bind(p, "uB", 1, frames[1])
            bind(p, "uF", 2, pixel[0])
            bind(p, "uG", 3, pixel[1])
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

    private fun findMotion() {
        val guess = lastValid
        val (cw, ch) = cells(COARSE_CELL)
        val (fw, fh) = cells(CELL)
        for (d in 0..1) {
            val from = frames[d]
            val to = frames[1 - d]
            // Coarse: 16-pixel blocks, moves up to 16 pixels in 2-pixel steps around no move, and around the last
            // pair's move (a fast scroll keeps going). Then 8-pixel blocks, every whole pixel around those guesses.
            search(coarseFbos[d], cw, ch, from, to, COARSE_CELL, samples = 8, stride = 2, guesses = 1, radius = 8, step = 2f,
                useLast = guess, lastTexture = last[d], coarseTexture = last[d], coarseW = fw, coarseH = fh, coarseCell = CELL)
            search(fineFbos[d], fw, fh, from, to, CELL, samples = 8, stride = 1, guesses = 6, radius = 1, step = 1f,
                useLast = guess, lastTexture = last[d], coarseTexture = coarse[d], coarseW = cw, coarseH = ch, coarseCell = COARSE_CELL)
            // Each pixel's own move.
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, pixelFbos[d])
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

    private fun search(
        target: Int, width: Int, height: Int, from: Int, to: Int, cell: Int, samples: Int, stride: Int, guesses: Int,
        radius: Int, step: Float, useLast: Boolean, lastTexture: Int, coarseTexture: Int, coarseW: Int, coarseH: Int,
        coarseCell: Int,
    ) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target)
        GLES20.glViewport(0, 0, width, height)
        val p = searchProgram
        GLES20.glUseProgram(p)
        bind(p, "uFrom", 0, from)
        bind(p, "uTo", 1, to)
        bind(p, "uCoarse", 2, coarseTexture)
        bind(p, "uLast", 3, lastTexture)
        val (fw, fh) = cells(CELL)
        GLES20.glUniform2i(loc(p, "uSize"), frameWidth, frameHeight)
        GLES20.glUniform1i(loc(p, "uCell"), cell)
        GLES20.glUniform1i(loc(p, "uSamples"), samples)
        GLES20.glUniform1i(loc(p, "uStride"), stride)
        GLES20.glUniform2i(loc(p, "uCoarseSize"), coarseW, coarseH)
        GLES20.glUniform1i(loc(p, "uCoarseCell"), coarseCell)
        GLES20.glUniform1i(loc(p, "uGuesses"), guesses)
        GLES20.glUniform2i(loc(p, "uLastSize"), fw, fh)
        GLES20.glUniform1i(loc(p, "uUseLast"), if (useLast) 1 else 0)
        GLES20.glUniform1i(loc(p, "uRadius"), radius)
        GLES20.glUniform1f(loc(p, "uStep"), step)
        drawQuad(p)
    }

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
        searchProgram = build(SEARCH, "search")
        refineProgram = build(REFINE, "refine")
        showProgram = build(SHOW, "show")
        timing = GLES20.glGetString(GLES20.GL_EXTENSIONS)?.contains("GL_EXT_disjoint_timer_query") == true
        if (timing) GLES30.glGenQueries(2, queries, 0)
        pending.fill(false)
        if (searchProgram == 0 || refineProgram == 0 || showProgram == 0) {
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
        val ids = IntArray(11)
        GLES20.glGenTextures(ids.size, ids, 0)
        var n = 0
        frames[0] = ids[n++]; frames[1] = ids[n++]; out = ids[n++]
        for (d in 0..1) { coarse[d] = ids[n++]; fine[d] = ids[n++]; last[d] = ids[n++]; pixel[d] = ids[n++] }
        for (f in frames) texture(f, width, height)
        texture(out, width, height)
        for (d in 0..1) {
            texture(coarse[d], cw, ch); texture(fine[d], fw, fh); texture(last[d], fw, fh); texture(pixel[d], width, height)
        }
        val fbos = IntArray(9)
        GLES20.glGenFramebuffers(fbos.size, fbos, 0)
        n = 0
        outFbo = fbos[n++]
        for (d in 0..1) { coarseFbos[d] = fbos[n++]; fineFbos[d] = fbos[n++]; lastFbos[d] = fbos[n++]; pixelFbos[d] = fbos[n++] }
        var ok = attach(outFbo, out)
        for (d in 0..1) {
            ok = ok && attach(coarseFbos[d], coarse[d]) && attach(fineFbos[d], fine[d]) && attach(lastFbos[d], last[d]) &&
                attach(pixelFbos[d], pixel[d])
        }
        lastValid = false
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        have = 0
        if (!ok) Log.w(TAG, "2D frame smoothing can't render to its textures here; it stays off")
        return ok
    }

    private fun release() {
        val textures = (intArrayOf(frames[0], frames[1], out) + coarse + fine + last + pixel).filter { it != 0 }
        if (textures.isNotEmpty()) GLES20.glDeleteTextures(textures.size, textures.toIntArray(), 0)
        val fbos = (intArrayOf(outFbo) + coarseFbos + fineFbos + lastFbos + pixelFbos).filter { it != 0 }
        if (fbos.isNotEmpty()) GLES20.glDeleteFramebuffers(fbos.size, fbos.toIntArray(), 0)
        frames.fill(0)
        for (a in listOf(coarse, coarseFbos, fine, fineFbos, last, lastFbos, pixel, pixelFbos)) a.fill(0)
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
