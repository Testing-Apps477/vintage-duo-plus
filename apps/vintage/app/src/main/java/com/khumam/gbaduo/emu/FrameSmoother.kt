package com.khumam.gbaduo.emu

import android.opengl.GLES20
import android.opengl.GLES30
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

private const val TAG = "FrameSmoother"

/** Longest side of the small grey copy the motion is searched in (kept small: the search shares the GPU with the game). */
private const val WORK_SIDE = 240
// The two moved frames are drawn at most this big (their longer side), every screen refresh: at an upscaled
// resolution (GLideN64 at 960 or more) full size cost the GPU more than the game itself. Only what moves is taken from
// them, and that is soft anyway; what stays put comes from the full-size frames.
private const val MOVED_SIDE = 960

/** Levels of the motion search, each half the size of the one before (level 0 is the work size). */
private const val LEVELS = 4

/** Floats in one frame's camera (see NativeCore.frameCamera): the 4x4 projection, the viewport, the frame buffer's size. */
const val CAMERA_VALUES = 22

/** The PS1 scene's own motion (see NativeCore.sceneMotion): two of these, older to newer and newer to older. */
private const val SCENE_MOTION_WIDTH = 160
private const val SCENE_MOTION_HEIGHT = 120
const val SCENE_MOTION_BYTES = SCENE_MOTION_WIDTH * SCENE_MOTION_HEIGHT * 4 * 2

/** GL_EXT_disjoint_timer_query's names (not in GLES30). */
private const val TIME_ELAPSED = 0x88BF
private const val GPU_DISJOINT = 0x8FBB

/** The shortest gap between two frames that is smoothed, and the longest: longer is a pause, a load or a cut. */
private const val MIN_INTERVAL = 1_000_000_000L / 125
private const val MAX_INTERVAL = 1_000_000_000L / 6
/** Aggressive (a test): gaps up to this long are smoothed too, so a game slowing to a few fps is still smoothed over. */
private const val MAX_INTERVAL_AGGRESSIVE = 1_000_000_000L / 3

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

// Motion in a field texel: a move between the two frames, in work pixels at 1/16 pixel steps,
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

// What the game itself says of a pixel's motion (PS1 on SwanStation, see NativeCore.sceneMotion): uShapes for this frame's
// pixels, uBack for the other's. shapeHidden: the two disagree there because something else is in front of it in the other
// frame, so the pictures not matching doesn't mean the motion is wrong.
private const val SHAPES = """
uniform sampler2D uShapes;
uniform sampler2D uBack;
uniform int uUseShapes;
bool shapeAt(sampler2D f, vec2 q, out vec2 h) {
    vec4 m = floor(texture(f, q / uWork) * 255.0 + 0.5);
    h = (vec2(m.r * 256.0 + m.g, m.b * 256.0 + m.a) - 32768.0) / 16384.0 * uWork;
    return uUseShapes == 1 && m.r + m.g + m.b + m.a > 0.0;
}
bool shapeHidden(vec2 q, vec2 h) {
    vec2 back;
    if (!shapeAt(uBack, q + h, back) || length(h + back) <= 1.5) return false;
    // Not on a shape's edge, where this pixel may belong to the one beside it.
    vec2 cell = uWork / vec2(textureSize(uShapes, 0));
    for (int k = 0; k < 4; k++) {
        vec2 side = k < 2 ? vec2(float(k * 2 - 1), 0.0) : vec2(0.0, float(k * 2 - 5));
        vec2 beside;
        if (shapeAt(uShapes, q + side * cell, beside) && length(beside - h) > 3.0) return false;
    }
    return true;
}
"""

// The motion of each pixel of one frame to the other, at one level of the search (level uLod: work pixels in
// blocks of 2^uLod). uKa / uKb say which frame the pixel is in: (0, 1) a pixel of the older frame and where it went
// in the newer one, (1, 0) a pixel of the newer frame and where it was in the older one. Each pixel starts from the
// best of: what the coarser level (or this level's last pass) found for it and the pixels around it, no motion, and
// what the last pair of frames found there (things in a game mostly keep moving the way they were). Then it tries
// small steps around that. Matches are judged on a 3x3 patch of the brightness, with a slight pull toward the
// neighbours' motion so flat areas, which match anywhere, move with what is around them.
private const val FLOW = """#version 300 es
precision highp float;
uniform sampler2D uLuma;
uniform sampler2D uInit;
uniform ivec2 uInitSize;
uniform float uInitScale;
uniform sampler2D uPrev;
uniform ivec2 uPrevSize;
uniform int uUsePrev;
uniform mat3 uCamera;
uniform int uUseCamera;
uniform float uLod;
uniform vec2 uWork;
uniform float uStep;
uniform int uRadius;
uniform float uLambda;
uniform float uKa;
uniform float uKb;
out vec4 o;
""" + CODEC + SHAPES + """
float cost(vec2 q, vec2 h) {
    float s = exp2(uLod);
    float sad = 0.0;
    for (int j = -1; j <= 1; j++) {
        for (int i = -1; i <= 1; i++) {
            vec2 p = q + vec2(float(i), float(j)) * s;
            vec2 pa = p + h * uKa;
            vec2 pb = p + h * uKb;
            // Past the picture's edge nothing can be matched: what comes into view there counts as a fair match,
            // so it keeps the motion around it instead of grabbing whatever looks a bit alike inside.
            if (any(lessThan(min(pa, pb), vec2(0.0))) || any(greaterThan(max(pa, pb), uWork))) { sad += 0.12; continue; }
            sad += abs(textureLod(uLuma, pa / uWork, uLod).r - textureLod(uLuma, pb / uWork, uLod).g);
        }
    }
    return sad / 9.0;
}
vec2 init(ivec2 c) { return decodeH(texelFetch(uInit, clamp(c, ivec2(0), uInitSize - 1), 0)); }
void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    float s = exp2(uLod);
    vec2 q = (vec2(p) + 0.5) * s;
    ivec2 ip = ivec2(floor((vec2(p) + 0.5) * uInitScale));
    vec2 c[8];
    c[0] = init(ip);
    c[1] = init(ip + ivec2(1, 0));
    c[2] = init(ip - ivec2(1, 0));
    c[3] = init(ip + ivec2(0, 1));
    c[4] = init(ip - ivec2(0, 1));
    c[5] = vec2(0.0);
    c[6] = uUsePrev == 1 ? decodeH(texelFetch(uPrev, clamp(ivec2(q), ivec2(0), uPrevSize - 1), 0)) : vec2(0.0);
    // Where the game's own camera moved this pixel (exact for far scenery as the camera turns; near things also
    // shift as it moves, which the small steps below take care of).
    c[7] = vec2(0.0);
    if (uUseCamera == 1) {
        vec3 r = uCamera * vec3(q, 1.0);
        if (r.z > 1e-4) c[7] = clamp(r.xy / r.z - q, vec2(-120.0), vec2(120.0));
    }
    vec2 anchor = (c[1] + c[2] + c[3] + c[4]) * 0.25;
    vec2 best = c[0];
    float bestCost = 1e9;
    for (int k = 0; k < 8; k++) {
        float e = cost(q, c[k]) + uLambda * length(c[k] - anchor) / s;
        if (e < bestCost) { bestCost = e; best = c[k]; }
    }
    vec2 centre = best;
    // Where the game itself moved the shape here (PS1 on SwanStation): that is what happened, so it is taken unless
    // the two frames plainly disagree (a shape drawn over by something the game didn't tell of).
    vec2 told;
    if (shapeAt(uShapes, q, told) && (cost(q, told) < bestCost + 0.08 || shapeHidden(q, told))) {
        o = encodeH(told);
        return;
    }
    for (int dy = -uRadius; dy <= uRadius; dy++) {
        for (int dx = -uRadius; dx <= uRadius; dx++) {
            if (dx == 0 && dy == 0) continue;
            vec2 h = centre + vec2(float(dx), float(dy)) * uStep;
            float e = cost(q, h) + uLambda * length(h - anchor) / s;
            if (e < bestCost) { bestCost = e; best = h; }
        }
    }
    o = encodeH(best);
}
"""

// How doubtful each pixel's motion is (red, 0 sure to 1 not at all): how badly its patch matches where it went,
// and whether the other frame's motion there leads back to it. Something that is hidden in the other frame (the
// ground behind a character) fails the second test, so it gives way to what covers it.
private const val CHECK = """#version 300 es
precision highp float;
uniform sampler2D uLuma;
uniform sampler2D uField;
uniform sampler2D uOther;
uniform ivec2 uSize;
uniform vec2 uWork;
uniform float uKa;
uniform float uKb;
out vec4 o;
""" + CODEC + SHAPES + """
vec2 at(sampler2D f, vec2 q) { return decodeH(texelFetch(f, clamp(ivec2(floor(q)), ivec2(0), uSize - 1), 0)); }
void main() {
    vec2 q = gl_FragCoord.xy;
    vec2 h = at(uField, q);
    float sad = 0.0;
    for (int j = -2; j <= 2; j++) for (int i = -2; i <= 2; i++) {
        vec2 p = q + vec2(float(i), float(j));
        sad += abs(textureLod(uLuma, (p + h * uKa) / uWork, 0.0).r - textureLod(uLuma, (p + h * uKb) / uWork, 0.0).g);
    }
    sad /= 25.0;
    // The game's own word for it (see SHAPES): the patch reaches over the shape's edge onto what moved otherwise, which
    // made every outline look doubtful, so only the pixel itself is compared.
    vec2 told;
    bool known = shapeAt(uShapes, q, told) && length(told - h) < 0.1;
    if (known) sad = min(sad, abs(textureLod(uLuma, (q + h * uKa) / uWork, 0.0).r - textureLod(uLuma, (q + h * uKb) / uWork, 0.0).g));
    vec2 back = at(uOther, q + h);
    float miss = length(h + back);
    float doubt = clamp(sad * 6.0 + max(miss - 0.75, 0.0) * 0.25, 0.0, 1.0);
    // Hidden in the other frame, but its motion is known: behind what hides it, and still far better than a guess.
    if (known && shapeHidden(q, h)) doubt = min(doubt, 0.5);
    o = vec4(doubt, 0.0, 0.0, 1.0);
}
"""

// One frame moved to time uK along its motion, as a mesh with a corner at every work pixel, so it stays in one
// piece. What is surest of its motion is drawn in front (the depth), and how sure (the alpha) says how much it counts.
private const val MESH_VERTEX = """#version 300 es
precision highp float;
uniform sampler2D uField;
uniform sampler2D uQual;
uniform ivec2 uSize;
uniform vec2 uWork;
uniform float uK;
uniform vec4 uValid;
out vec2 vSrc;
out float vQ;
out float vOut;
out float vMove;
""" + CODEC + """
void main() {
    ivec2 c = ivec2(gl_VertexID % uSize.x, gl_VertexID / uSize.x);
    vec2 p = vec2(c) + 0.5;
    vec2 h = decodeH(texelFetch(uField, c, 0));
    vSrc = p / uWork;
    vMove = length(h);
    vQ = texelFetch(uQual, c, 0).r;
    vOut = any(lessThan(vSrc, uValid.xy)) || any(greaterThan(vSrc, uValid.zw)) ? 1.0 : 0.0;
    gl_Position = vec4(((p + uK * h) / uWork) * 2.0 - 1.0, 0.0, 1.0);
}
"""

// A triangle stretched across the edge between two motions (a character's outline over the moving ground) covers
// far more screen than picture: it goes to the back and hardly counts, so the other frame's view shows there.
private const val MESH = """#version 300 es
precision highp float;
uniform sampler2D uFrame;
uniform sampler2D uOther;
uniform vec2 uFrameSize;
uniform vec2 uStretch;
uniform vec2 uTrust;
in vec2 vSrc;
in float vQ;
in float vOut;
in float vMove;
out vec4 o;
void main() {
    // A triangle reaching into the picture's black border (or past its edge) isn't drawn at all: dragged along, the
    // border would smear into the picture. The other frame's view fills in there.
    if (vOut > 0.0) discard;
    vec2 jx = dFdx(vSrc) * uFrameSize;
    vec2 jy = dFdy(vSrc) * uFrameSize;
    float area = abs(jx.x * jy.y - jx.y * jy.x);
    float bad = max(smoothstep(uTrust.x, uTrust.y, vQ), 1.0 - smoothstep(uStretch.x, uStretch.y, area));
    // A pixel that is the same in both frames at the same spot didn't move (the HUD over a moving background):
    // carried along with its neighbours' motion it would smear, so it goes to the back.
    vec3 c = texture(uFrame, vSrc).rgb;
    vec3 d = abs(c - texture(uOther, vSrc).rgb);
    float stays = (1.0 - smoothstep(0.02, 0.05, max(d.r, max(d.g, d.b)))) * smoothstep(0.1, 0.3, vMove);
    bad = max(bad, stays);
    gl_FragDepth = 0.01 + 0.98 * bad;
    o = vec4(c, 0.02 + 0.98 * (1.0 - bad));
}
"""

// How far apart the two moved frames are around each work pixel (red, 0 to 1): a 13x13 picture-pixel patch's mean
// difference, where both reach. Where it is high the motion tore (a character's limbs), and the nearer real frame is
// shown instead. Worked out once at the work size, not for every picture pixel.
private const val TORN = """#version 300 es
precision highp float;
uniform sampler2D uWa;
uniform sampler2D uWb;
in vec2 vUv;
out vec4 o;
void main() {
    vec2 px = 6.0 / vec2(textureSize(uWa, 0));
    float torn = 0.0;
    for (int j = -1; j <= 1; j++) for (int i = -1; i <= 1; i++) {
        vec2 q = vUv + vec2(float(i), float(j)) * px;
        vec4 xa = texture(uWa, q);
        vec4 xb = texture(uWb, q);
        vec3 g = abs(xa.rgb - xb.rgb);
        torn += xa.a > 0.0 && xb.a > 0.0 ? max(g.r, max(g.g, g.b)) : 0.0;
    }
    o = vec4(torn / 9.0, 0.0, 0.0, 1.0);
}
"""

// The in-between picture at time uT: the two moved frames mixed by time and by how sure each is. Where neither is
// there at all (the picture's own black border) the frames are mixed as they are.
private const val COMPOSE = """#version 300 es
precision highp float;
uniform sampler2D uA;
uniform sampler2D uB;
uniform sampler2D uWa;
uniform sampler2D uWb;
uniform sampler2D uTorn;
uniform float uT;
uniform float uCrisp;
uniform float uAggressive;
uniform sampler2D uShapes;
uniform sampler2D uBack;
uniform int uUseShapes;
uniform vec4 uValidA;
uniform vec4 uValidB;
in vec2 vUv;
out vec4 o;
bool inside(vec2 p, vec4 r) { return all(greaterThanEqual(p, r.xy)) && all(lessThanEqual(p, r.zw)); }
void main() {
    vec4 a = texture(uA, vUv);
    vec4 b = texture(uB, vUv);
    vec4 plain = mix(a, b, uT);
    if (!inside(vUv, uValidA) && !inside(vUv, uValidB)) { o = plain; return; }
    vec4 wa = texture(uWa, vUv);
    vec4 wb = texture(uWb, vUv);
    float ka = wa.a < 0.01 ? 0.0 : (wa.a - 0.02) / 0.98;
    float kb = wb.a < 0.01 ? 0.0 : (wb.a - 0.02) / 0.98;
    float fa = (1.0 - uT) * ka;
    float fb = uT * kb;
    vec3 c;
    // Only one frame's view reaches here (what comes into view at the picture's edge): moved where it is sure,
    // and where it isn't, shown as it is rather than smeared.
    if (wa.a > 0.0 && wb.a <= 0.0) c = mix(a.rgb, wa.rgb, ka);
    else if (wb.a > 0.0 && wa.a <= 0.0) c = mix(b.rgb, wb.rgb, kb);
    else if (fa + fb > 0.02) c = (wa.rgb * fa + wb.rgb * fb) / (fa + fb);
    else if (wa.a > 0.0 && wb.a > 0.0) c = mix(wa.rgb, wb.rgb, uT);
    else c = plain.rgb;
    // Something that stays put (the HUD, a still background) while what's around it moves can be dragged along by
    // its neighbours' motion. Where the two frames are the same here but their moved views don't agree, it didn't move.
    vec3 d = abs(a.rgb - b.rgb);
    float still = max(d.r, max(d.g, d.b));
    vec3 e = abs(wa.rgb - wb.rgb);
    float apart = wa.a > 0.0 && wb.a > 0.0 ? max(e.r, max(e.g, e.b)) : 1.0;
    float torn = texture(uTorn, vUv).r;
    vec3 held = uT < 0.5 ? a.rgb : b.rgb;
    // Crisp: torn sooner, and wherever neither moved frame is sure of its motion, the nearer real frame too.
    float unsure = uCrisp * (1.0 - smoothstep(0.05, 0.25, 2.0 * max(fa, fb)));
    // Aggressive (a test): the guess is kept even where the moved frames tore, never the real frame held.
    // Nor where the game told how both frames' shapes moved (see SHAPES): there the motion isn't a guess.
    bool told = uUseShapes == 1 && dot(texture(uShapes, vUv), vec4(1.0)) > 0.0 && dot(texture(uBack, vUv), vec4(1.0)) > 0.0;
    c = mix(c, held, (told ? 0.0 : 1.0 - uAggressive) * max(smoothstep(mix(0.1, 0.05, uCrisp), mix(0.2, 0.12, uCrisp), torn), unsure));
    c = mix(c, plain.rgb, (1.0 - smoothstep(0.02, 0.05, still)) * smoothstep(0.04, 0.12, apart - still));
    o = vec4(c, 1.0);
}
"""

// What changed over the scene between two pictures (a menu, a cursor), put into the older frame of the pair too, so it
// shows at once and stays put while the scene under it is still on its way to the newer frame.
private const val PATCH = """#version 300 es
precision highp float;
uniform sampler2D uWas;
uniform sampler2D uNow;
out vec4 o;
void main() {
    ivec2 p = ivec2(gl_FragCoord.xy);
    vec4 now = texelFetch(uNow, p, 0);
    if (now.rgb == texelFetch(uWas, p, 0).rgb) discard;
    o = now;
}
"""

/**
 * Frame smoothing: makes in-between pictures from the last two different frames the game showed, so a game drawing
 * at 20, 30 or 60 fps moves at the screen's own rate (up to 120 Hz). It works only on finished pictures, the way TV
 * motion smoothing or Lossless Scaling do: nothing in the game is touched. On the GPU, the motion of every pixel is
 * found both ways (older to newer, newer to older) over a small grey copy, coarse to fine; then each frame is moved
 * along it as a mesh, so things stay in one piece, and the two are mixed by how sure each one's motion is: what one
 * frame can't see (the ground behind a running character) is taken from the other. It shows one source frame late,
 * the price of having the next picture to move toward.
 *
 * GL thread only, on an ES 3 context. [push] each new different frame; [render] once per screen refresh.
 */
class FrameSmoother {
    private var lumaProgram = 0
    private var flowProgram = 0
    private var checkProgram = 0
    private var meshProgram = 0
    private var composeProgram = 0
    private var tornProgram = 0
    private var patchProgram = 0
    // Where each frame's picture really is (u0, v0, u1, v1), inside any black border the game draws around it.
    private val valid = arrayOf(floatArrayOf(0f, 0f, 1f, 1f), floatArrayOf(0f, 0f, 1f, 1f))
    private var failed = false
    private var linear = 0              // a sampler: the two frames read smoothly between their pixels

    private val frames = IntArray(2)    // [0]: the older frame (A), [1]: the newer (B)
    private var spare = 0               // the next picture over the same scene goes here (see [overlay])
    private var patchFbo = 0
    private var frameWidth = 0
    private var frameHeight = 0
    private var have = 0                // how many of the two frames hold a picture

    private var luma = 0
    private var lumaFbo = 0
    private var workWidth = 0
    private var workHeight = 0
    private var movedWidth = 0
    private var movedHeight = 0
    private val levelWidth = IntArray(LEVELS)
    private val levelHeight = IntArray(LEVELS)
    private val pyramid = IntArray(LEVELS * 2)      // two work textures per level
    private val pyramidFbos = IntArray(LEVELS * 2)
    // Per direction (0: older to newer, 1: newer to older): the motion being found, the last found (this pair's
    // once found, and the next pair's first guess), and how doubtful it is.
    private val found = IntArray(2)
    private val foundFbos = IntArray(2)
    private val last = IntArray(2)
    private val lastFbos = IntArray(2)
    private val doubt = IntArray(2)
    private val doubtFbos = IntArray(2)
    private var lastValid = false
    private var zero = 0                // 1x1: no motion
    private val moved = IntArray(2)     // each frame moved to the time shown
    private val movedFbos = IntArray(2)
    private var torn = 0                // how torn the motion is (see TORN), at the work size
    private var tornFbo = 0
    private var depth = 0
    private var mesh = 0                // vertex array with the grid's index buffer
    private var meshIndices = 0
    private var meshCount = 0
    private var out = 0
    private var outFbo = 0
    // GPU time of finding the motion (0) and of one picture (1), for the performance overlay; where the GPU can say.
    private var timing = false
    private val queries = IntArray(2)
    private val pending = BooleanArray(2)

    // Each frame's camera, when the game told it (N64 on GLideN64): [0] the older frame's, [1] the newer's. From the two,
    // how the camera moved each work pixel, both ways (column-major 3x3, on work pixels), when cameraMoveOk.
    private val cameras = arrayOf(FloatArray(CAMERA_VALUES), FloatArray(CAMERA_VALUES))
    private val cameraOk = BooleanArray(2)
    private val cameraMove = arrayOf(FloatArray(9), FloatArray(9))
    private var cameraMoveOk = false

    // How the shapes the game drew moved between the two frames, both ways, when it said (shapesOk).
    private val shapes = IntArray(2)
    private var shapesOk = false

    private var newerAt = 0L            // when the newer frame came
    private var interval = 0L           // the gap between the two frames; 0: don't smooth between them
    private val quad: FloatBuffer = ByteBuffer.allocateDirect(8 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        .apply { put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); position(0) }

    /** How sure a motion must look before it is used: 0 careful (more plain mixing) to 2 bold. */
    var strength = 1

    /** Crisp look: the nearer real frame wherever the in-between guess is unsure, instead of the guess. */
    var crisp = false

    /**
     * A test look: smooths over what the normal look deliberately leaves alone. Longer gaps (a game dropping to a few
     * fps), motion it is less sure of, stretched shapes, and places where the moved frames tore all get the guess
     * instead of the real frame. More smoothing, and more visible mistakes. Off, nothing differs from the normal look.
     */
    var aggressive = false

    /** True when nothing new has come for a while (a pause, a menu): the newer frame is up and stays. */
    fun idle(now: Long): Boolean = have < 2 || now - newerAt > maxOf(interval, MIN_INTERVAL) * 2 + 150_000_000L

    /** Forget both frames: a new GL context, a size change, or smoothing turned off. */
    fun reset() {
        have = 0
        lastValid = false
        cameraOk.fill(false)
    }

    /** A new GL context: every object of the old one is gone. */
    fun contextLost() {
        lumaProgram = 0; flowProgram = 0; checkProgram = 0; meshProgram = 0; composeProgram = 0; tornProgram = 0; patchProgram = 0
        frames.fill(0); pyramid.fill(0); pyramidFbos.fill(0); shapes.fill(0)
        for (a in listOf(found, foundFbos, last, lastFbos, doubt, doubtFbos, moved, movedFbos)) a.fill(0)
        luma = 0; lumaFbo = 0; out = 0; outFbo = 0; torn = 0; tornFbo = 0; spare = 0; patchFbo = 0; linear = 0; zero = 0; depth = 0; mesh = 0; meshIndices = 0
        queries.fill(0); pending.fill(false); timing = false
        locations.clear()
        frameWidth = 0; frameHeight = 0; workWidth = 0; workHeight = 0
        failed = false
        have = 0
    }

    /**
     * A new different frame ([pixels], RGBA, [width] x [height]) that the game finished at [at] (System.nanoTime).
     * Returns false when smoothing can't run here (no ES 3, a shader that won't build): show frames as they are.
     */
    fun push(pixels: ByteBuffer, width: Int, height: Int, at: Long, camera: FloatArray? = null, motion: ByteBuffer? = null): Boolean {
        if (failed || !setUp()) return false
        if (width != frameWidth || height != frameHeight) {
            if (!allocate(width, height)) { failed = true; return false }
        }
        // The pair is shown over the time between them: [at] comes from a steadied clock, so a 20 fps game's frames
        // are a steady 50 ms apart and a game that switches between 20 and 30 fps is followed frame by frame.
        val gap = at - newerAt
        interval = if (have >= 1 && gap in MIN_INTERVAL..(if (aggressive) MAX_INTERVAL_AGGRESSIVE else MAX_INTERVAL)) gap else 0L
        val older = frames[0]
        frames[0] = frames[1]
        frames[1] = older
        valid[0] = valid[1].also { valid[1] = valid[0] }
        pictureBounds(pixels, width, height, valid[1])
        cameras[0] = cameras[1].also { cameras[1] = cameras[0] }
        cameraOk[0] = cameraOk[1]
        cameraOk[1] = camera != null
        if (camera != null) camera.copyInto(cameras[1], 0, 0, CAMERA_VALUES)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, frames[1])
        pixels.clear()
        GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        shapesOk = motion != null
        if (motion != null) for (d in 0..1) {
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, shapes[d])
            motion.clear()
            motion.position(d * SCENE_MOTION_BYTES / 2)
            GLES20.glTexSubImage2D(
                GLES20.GL_TEXTURE_2D, 0, 0, 0, SCENE_MOTION_WIDTH, SCENE_MOTION_HEIGHT,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, motion,
            )
        }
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

    /**
     * The newest frame again with only what is drawn over the scene changed ([pixels], as [push] takes them): it shows
     * at once, and the scene keeps moving between the two frames as it was. Returns false as [push] does.
     */
    fun overlay(pixels: ByteBuffer, width: Int, height: Int, at: Long): Boolean {
        if (have == 0 || width != frameWidth || height != frameHeight) return push(pixels, width, height, at)
        if (failed) return false
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, spare)
        pixels.clear()
        GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
        if (have == 2) {
            withPlainState {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, patchFbo)
                GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, frames[0], 0)
                GLES20.glViewport(0, 0, width, height)
                GLES20.glUseProgram(patchProgram)
                bind(patchProgram, "uWas", 0, frames[1])
                bind(patchProgram, "uNow", 1, spare)
                drawQuad(patchProgram)
                GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            }
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        }
        spare = frames[1].also { frames[1] = spare }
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
        collectTimes()
        val timed = startTimer(1)
        withPlainState { draw(t) }
        endTimer(1, timed)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        return out
    }

    private fun draw(t: Float) {
        val (low, high) = when (strength) {
            0 -> 0.0f to 0.6f
            2 -> 0.2f to 1.0f
            else -> 0.0f to 1.0f
        }
        // Each frame moved to time t: the older forward along its motion, the newer back along its own.
        val clear = FloatArray(4)
        GLES20.glGetFloatv(GLES20.GL_COLOR_CLEAR_VALUE, clear, 0)
        GLES20.glClearColor(0f, 0f, 0f, 0f)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthFunc(GLES20.GL_LESS)
        GLES20.glDepthMask(true)
        val p = meshProgram
        GLES20.glUseProgram(p)
        for (k in 0..1) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, movedFbos[k])
            GLES20.glViewport(0, 0, movedWidth, movedHeight)
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            bind(p, "uField", 0, last[k])
            bind(p, "uQual", 1, doubt[k])
            bind(p, "uFrame", 2, frames[k], smooth = true)
            bind(p, "uOther", 3, frames[1 - k], smooth = true)
            GLES20.glUniform2i(loc(p, "uSize"), workWidth, workHeight)
            GLES20.glUniform2f(loc(p, "uWork"), workWidth.toFloat(), workHeight.toFloat())
            GLES20.glUniform1f(loc(p, "uK"), if (k == 0) t else 1f - t)
            valid[k].let { GLES20.glUniform4f(loc(p, "uValid"), it[0], it[1], it[2], it[3]) }
            GLES20.glUniform2f(loc(p, "uFrameSize"), movedWidth.toFloat(), movedHeight.toFloat())
            if (aggressive) {
                GLES20.glUniform2f(loc(p, "uStretch"), 0.05f, 0.3f)
                GLES20.glUniform2f(loc(p, "uTrust"), 0.4f, 1.2f)
            } else {
                GLES20.glUniform2f(loc(p, "uStretch"), 0.15f, 0.6f)
                GLES20.glUniform2f(loc(p, "uTrust"), low, high)
            }
            GLES30.glBindVertexArray(mesh)
            GLES20.glDrawElements(GLES20.GL_TRIANGLES, meshCount, GLES20.GL_UNSIGNED_INT, 0)
            GLES30.glBindVertexArray(0)
        }
        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glClearColor(clear[0], clear[1], clear[2], clear[3])

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, tornFbo)
        GLES20.glViewport(0, 0, workWidth, workHeight)
        val tp = tornProgram
        GLES20.glUseProgram(tp)
        bind(tp, "uWa", 0, moved[0], smooth = true)
        bind(tp, "uWb", 1, moved[1], smooth = true)
        drawQuad(tp)

        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, outFbo)
        GLES20.glViewport(0, 0, frameWidth, frameHeight)
        val c = composeProgram
        GLES20.glUseProgram(c)
        bind(c, "uA", 0, frames[0], smooth = true)
        bind(c, "uB", 1, frames[1], smooth = true)
        val scaled = movedWidth != frameWidth || movedHeight != frameHeight
        bind(c, "uWa", 2, moved[0], smooth = scaled)
        bind(c, "uWb", 3, moved[1], smooth = scaled)
        bind(c, "uTorn", 4, torn, smooth = true)
        bind(c, "uShapes", 5, shapes[0])
        bind(c, "uBack", 6, shapes[1])
        GLES20.glUniform1i(loc(c, "uUseShapes"), if (shapesOk) 1 else 0)
        GLES20.glUniform1f(loc(c, "uT"), t)
        GLES20.glUniform1f(loc(c, "uCrisp"), if (crisp && !aggressive) 1f else 0f)
        GLES20.glUniform1f(loc(c, "uAggressive"), if (aggressive) 1f else 0f)
        valid[0].let { GLES20.glUniform4f(loc(c, "uValidA"), it[0], it[1], it[2], it[3]) }
        valid[1].let { GLES20.glUniform4f(loc(c, "uValidB"), it[0], it[1], it[2], it[3]) }
        drawQuad(c)
        unbindSamplers()
    }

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
            if (disjoint[0] != 0) continue // the GPU's clock jumped: this time means nothing
            val nanos = value[0].toLong() and 0xFFFFFFFFL
            if (k == 0) FrameStats.motionGpu(nanos) else FrameStats.pictureGpu(nanos)
        }
    }

    /** Runs [block] with blending and the scissor off (the screen's drawing may leave them on), then puts them back. */
    private inline fun withPlainState(block: () -> Unit) {
        val blend = GLES20.glIsEnabled(GLES20.GL_BLEND)
        val scissor = GLES20.glIsEnabled(GLES20.GL_SCISSOR_TEST)
        if (blend) GLES20.glDisable(GLES20.GL_BLEND)
        if (scissor) GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
        try {
            block()
        } finally {
            if (blend) GLES20.glEnable(GLES20.GL_BLEND)
            if (scissor) GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
        }
    }

    private fun findMotion() {
        // The two frames' brightness at the work size, and its smaller copies.
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, lumaFbo)
        GLES20.glViewport(0, 0, workWidth, workHeight)
        GLES20.glUseProgram(lumaProgram)
        bind(lumaProgram, "uA", 0, frames[0], smooth = true)
        bind(lumaProgram, "uB", 1, frames[1], smooth = true)
        drawQuad(lumaProgram)
        unbindSamplers()
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, luma)
        GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D)

        cameraMoveOk = cameraOk[0] && cameraOk[1] &&
            cameraMove(cameras[0], cameras[1], cameraMove[0]) && cameraMove(cameras[1], cameras[0], cameraMove[1])

        val guess = lastValid
        val top = LEVELS - 1
        for (d in 0..1) {
            val ka = if (d == 0) 0f else 1f
            // Coarsest (1/8 size): moves up to 16 work pixels around no motion and the last pair's, then once more
            // around what the neighbours found. Then each finer level starts from the one before, and the finest
            // gets a second, half-pixel pass.
            if (guess) flow(d, ka, level(top, 0), top, last[d], workWidth, workHeight, (1 shl top).toFloat(), 4f, 4)
            else flow(d, ka, level(top, 0), top, zero, 1, 1, 0f, 4f, 4)
            flow(d, ka, level(top, 1), top, pyramid[top * 2], levelWidth[top], levelHeight[top], 1f, 2f, 1)
            var from = pyramid[top * 2 + 1]
            for (l in top - 1 downTo 0) {
                flow(d, ka, level(l, 0), l, from, levelWidth[l + 1], levelHeight[l + 1], 0.5f, (1 shl l).toFloat(), 1)
                from = pyramid[l * 2]
            }
            flow(d, ka, foundFbos[d], 0, from, workWidth, workHeight, 1f, 0.5f, 1)
        }
        // How doubtful each direction's motion is, now that both are known.
        for (d in 0..1) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, doubtFbos[d])
            GLES20.glViewport(0, 0, workWidth, workHeight)
            val p = checkProgram
            GLES20.glUseProgram(p)
            bind(p, "uLuma", 0, luma)
            bind(p, "uField", 1, found[d])
            bind(p, "uOther", 2, found[1 - d])
            GLES20.glUniform2i(loc(p, "uSize"), workWidth, workHeight)
            GLES20.glUniform2f(loc(p, "uWork"), workWidth.toFloat(), workHeight.toFloat())
            GLES20.glUniform1f(loc(p, "uKa"), if (d == 0) 0f else 1f)
            GLES20.glUniform1f(loc(p, "uKb"), if (d == 0) 1f else 0f)
            bind(p, "uShapes", 3, shapes[d])
            bind(p, "uBack", 4, shapes[1 - d])
            GLES20.glUniform1i(loc(p, "uUseShapes"), if (shapesOk) 1 else 0)
            drawQuad(p)
        }
        // What was found becomes the last found: shown now, and the next pair's first guess.
        for (d in 0..1) {
            found[d] = last[d].also { last[d] = found[d] }
            foundFbos[d] = lastFbos[d].also { lastFbos[d] = foundFbos[d] }
        }
        lastValid = true
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
    }

    private fun level(l: Int, k: Int) = pyramidFbos[l * 2 + k]

    private fun flow(
        direction: Int, ka: Float, target: Int, lod: Int, init: Int, initW: Int, initH: Int, initScale: Float,
        step: Float, radius: Int,
    ) {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target)
        GLES20.glViewport(0, 0, levelWidth[lod], levelHeight[lod])
        val p = flowProgram
        GLES20.glUseProgram(p)
        bind(p, "uLuma", 0, luma)
        bind(p, "uInit", 1, init)
        bind(p, "uPrev", 2, last[direction])
        GLES20.glUniform2i(loc(p, "uInitSize"), initW, initH)
        GLES20.glUniform1f(loc(p, "uInitScale"), initScale)
        GLES20.glUniform2i(loc(p, "uPrevSize"), workWidth, workHeight)
        GLES20.glUniform1i(loc(p, "uUsePrev"), if (lastValid) 1 else 0)
        GLES20.glUniformMatrix3fv(loc(p, "uCamera"), 1, false, cameraMove[direction], 0)
        GLES20.glUniform1i(loc(p, "uUseCamera"), if (cameraMoveOk) 1 else 0)
        bind(p, "uShapes", 3, shapes[direction])
        bind(p, "uBack", 4, shapes[1 - direction])
        GLES20.glUniform1i(loc(p, "uUseShapes"), if (shapesOk) 1 else 0)
        GLES20.glUniform1f(loc(p, "uLod"), lod.toFloat())
        GLES20.glUniform2f(loc(p, "uWork"), workWidth.toFloat(), workHeight.toFloat())
        GLES20.glUniform1f(loc(p, "uStep"), step)
        GLES20.glUniform1i(loc(p, "uRadius"), radius)
        GLES20.glUniform1f(loc(p, "uLambda"), 0.002f)
        GLES20.glUniform1f(loc(p, "uKa"), ka)
        GLES20.glUniform1f(loc(p, "uKb"), 1f - ka)
        drawQuad(p)
    }

    /**
     * How the camera's turn between [from] and [to] (two frames' cameras, see [CAMERA_VALUES]) moves a work pixel, into
     * [out]: a 3x3 map on work pixels (column-major), from where a point far away was in the first frame to where it
     * is in the second. False when either camera isn't a perspective one.
     */
    private fun cameraMove(from: FloatArray, to: FloatArray, out: FloatArray): Boolean {
        val a = screenFrom(from) ?: return false
        val b = screenFrom(to) ?: return false
        val inverse = invert3(a) ?: return false
        multiply3(b, inverse, out)
        return true
    }

    /**
     * A camera's map from a direction in the game's world (x, y, z) to its work pixel (homogeneous), column-major: the
     * projection's x, y and w columns, then the viewport onto the frame buffer, scaled to the work size. Null for a
     * camera that isn't a perspective one.
     */
    private fun screenFrom(camera: FloatArray): FloatArray? {
        fun m(row: Int, column: Int) = camera[row * 4 + column]
        if (kotlin.math.abs(m(2, 3)) < 0.01f) return null
        val width = camera[20]
        val height = camera[21]
        if (width < 8f || height < 8f) return null
        // Column form of the projection's x, y, w columns: clip = c * direction.
        val c = FloatArray(9)
        val columns = intArrayOf(0, 1, 3)
        for (k in 0..2) for (i in 0..2) c[i * 3 + k] = m(i, columns[k])   // column i, row k
        // Normalised device coordinates to work pixels: y up in the game, down in the frame.
        val sx = kotlin.math.abs(camera[16]) / width * workWidth
        val sy = kotlin.math.abs(camera[17]) / height * workHeight
        val tx = camera[18] / width * workWidth
        val ty = camera[19] / height * workHeight
        val t = floatArrayOf(sx, 0f, 0f, 0f, -sy, 0f, tx, ty, 1f)
        val out = FloatArray(9)
        multiply3(t, c, out)
        return out
    }

    private fun multiply3(a: FloatArray, b: FloatArray, out: FloatArray) {
        for (col in 0..2) for (row in 0..2) {
            var sum = 0f
            for (k in 0..2) sum += a[k * 3 + row] * b[col * 3 + k]
            out[col * 3 + row] = sum
        }
    }

    private fun invert3(m: FloatArray): FloatArray? {
        fun e(row: Int, col: Int) = m[col * 3 + row].toDouble()
        val det = e(0, 0) * (e(1, 1) * e(2, 2) - e(1, 2) * e(2, 1)) -
            e(0, 1) * (e(1, 0) * e(2, 2) - e(1, 2) * e(2, 0)) +
            e(0, 2) * (e(1, 0) * e(2, 1) - e(1, 1) * e(2, 0))
        if (kotlin.math.abs(det) < 1e-12) return null
        val out = FloatArray(9)
        for (row in 0..2) for (col in 0..2) {
            // Cofactor of (col, row), over the determinant.
            val r0 = (0..2).filter { it != col }
            val c0 = (0..2).filter { it != row }
            val minor = e(r0[0], c0[0]) * e(r0[1], c0[1]) - e(r0[0], c0[1]) * e(r0[1], c0[0])
            val sign = if ((row + col) % 2 == 0) 1.0 else -1.0
            out[col * 3 + row] = (sign * minor / det).toFloat()
        }
        return out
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

    private fun setUp(): Boolean {
        if (composeProgram != 0) return true
        lumaProgram = build(LUMA, "luma")
        flowProgram = build(FLOW, "flow")
        checkProgram = build(CHECK, "check")
        meshProgram = build(MESH, "mesh", MESH_VERTEX)
        tornProgram = build(TORN, "torn")
        patchProgram = build(PATCH, "patch")
        composeProgram = build(COMPOSE, "compose")
        val samplers = IntArray(1)
        GLES30.glGenSamplers(1, samplers, 0)
        linear = samplers[0]
        GLES30.glSamplerParameteri(linear, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES30.glSamplerParameteri(linear, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES30.glSamplerParameteri(linear, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES30.glSamplerParameteri(linear, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        timing = GLES20.glGetString(GLES20.GL_EXTENSIONS)?.contains("GL_EXT_disjoint_timer_query") == true
        if (timing) GLES30.glGenQueries(2, queries, 0)
        pending.fill(false)
        if (lumaProgram == 0 || flowProgram == 0 || checkProgram == 0 || meshProgram == 0 || tornProgram == 0 || patchProgram == 0 || composeProgram == 0) {
            failed = true
            composeProgram = 0
            return false
        }
        return true
    }

    private fun allocate(width: Int, height: Int): Boolean {
        release()
        frameWidth = width
        frameHeight = height
        val shrink = minOf(1f, MOVED_SIDE.toFloat() / maxOf(width, height))
        movedWidth = maxOf(16, (width * shrink).toInt())
        movedHeight = maxOf(16, (height * shrink).toInt())
        val scale = maxOf(1, (maxOf(width, height) + WORK_SIDE - 1) / WORK_SIDE)
        workWidth = (width / scale).coerceAtLeast(16)
        workHeight = (height / scale).coerceAtLeast(16)
        for (l in 0 until LEVELS) {
            levelWidth[l] = (workWidth shr l).coerceAtLeast(1)
            levelHeight[l] = (workHeight shr l).coerceAtLeast(1)
        }

        val count = 4 + LEVELS * 2 + 6 + 1 + 2 + 1 + 1 + 2
        val ids = IntArray(count)
        GLES20.glGenTextures(count, ids, 0)
        var n = 0
        frames[0] = ids[n++]; frames[1] = ids[n++]; luma = ids[n++]; out = ids[n++]
        for (k in pyramid.indices) pyramid[k] = ids[n++]
        for (d in 0..1) { found[d] = ids[n++]; last[d] = ids[n++]; doubt[d] = ids[n++] }
        zero = ids[n++]
        moved[0] = ids[n++]; moved[1] = ids[n++]
        torn = ids[n++]
        spare = ids[n++]
        shapes[0] = ids[n++]; shapes[1] = ids[n++]
        // Nearest, like the game's own texture, since either frame may be shown as it is; the passes read them
        // through [linear].
        for (f in frames) texture(f, width, height)
        texture(spare, width, height)
        for (s in shapes) texture(s, SCENE_MOTION_WIDTH, SCENE_MOTION_HEIGHT)
        texture(out, width, height)
        for (m in moved) texture(m, movedWidth, movedHeight)
        texture(torn, workWidth, workHeight)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, luma)
        GLES30.glTexStorage2D(GLES20.GL_TEXTURE_2D, LEVELS, GLES30.GL_RG8, workWidth, workHeight)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        clamp()
        for (l in 0 until LEVELS) for (k in 0..1) texture(pyramid[l * 2 + k], levelWidth[l], levelHeight[l])
        for (d in 0..1) { texture(found[d], workWidth, workHeight); texture(last[d], workWidth, workHeight); texture(doubt[d], workWidth, workHeight) }
        // No motion: 2048 in each 12-bit half (see CODEC).
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, zero)
        val still = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder()).put(byteArrayOf(32, 0, 32, 0)).also { it.position(0) }
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, 1, 1, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, still)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)

        val rb = IntArray(1)
        GLES20.glGenRenderbuffers(1, rb, 0)
        depth = rb[0]
        GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, depth)
        GLES20.glRenderbufferStorage(GLES20.GL_RENDERBUFFER, GLES30.GL_DEPTH_COMPONENT24, movedWidth, movedHeight)
        GLES20.glBindRenderbuffer(GLES20.GL_RENDERBUFFER, 0)

        val fboCount = 2 + LEVELS * 2 + 6 + 2 + 1 + 1
        val fbos = IntArray(fboCount)
        GLES20.glGenFramebuffers(fboCount, fbos, 0)
        n = 0
        lumaFbo = fbos[n++]; outFbo = fbos[n++]
        for (k in pyramidFbos.indices) pyramidFbos[k] = fbos[n++]
        for (d in 0..1) { foundFbos[d] = fbos[n++]; lastFbos[d] = fbos[n++]; doubtFbos[d] = fbos[n++] }
        movedFbos[0] = fbos[n++]; movedFbos[1] = fbos[n++]
        tornFbo = fbos[n++]
        patchFbo = fbos[n++]
        var ok = attach(lumaFbo, luma) && attach(outFbo, out)
        for (k in pyramid.indices) ok = ok && attach(pyramidFbos[k], pyramid[k])
        for (d in 0..1) ok = ok && attach(foundFbos[d], found[d]) && attach(lastFbos[d], last[d]) && attach(doubtFbos[d], doubt[d])
        for (k in 0..1) ok = ok && attach(movedFbos[k], moved[k], depth)
        ok = ok && attach(tornFbo, torn)

        // The mesh: a corner at every work pixel, two triangles per square of four.
        meshCount = (workWidth - 1) * (workHeight - 1) * 6
        val indices = ByteBuffer.allocateDirect(meshCount * 4).order(ByteOrder.nativeOrder()).asIntBuffer()
        for (y in 0 until workHeight - 1) for (x in 0 until workWidth - 1) {
            val i = y * workWidth + x
            indices.put(i).put(i + 1).put(i + workWidth).put(i + 1).put(i + workWidth + 1).put(i + workWidth)
        }
        indices.position(0)
        val vao = IntArray(1)
        GLES30.glGenVertexArrays(1, vao, 0)
        mesh = vao[0]
        val buffer = IntArray(1)
        GLES20.glGenBuffers(1, buffer, 0)
        meshIndices = buffer[0]
        GLES30.glBindVertexArray(mesh)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, meshIndices)
        GLES20.glBufferData(GLES20.GL_ELEMENT_ARRAY_BUFFER, meshCount * 4, indices, GLES20.GL_STATIC_DRAW)
        GLES30.glBindVertexArray(0)
        GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)

        lastValid = false
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        have = 0
        if (!ok) Log.w(TAG, "Frame smoothing can't render to its textures here; it stays off")
        return ok
    }

    private fun release() {
        val textures = (intArrayOf(frames[0], frames[1], spare, luma, out, zero, torn) + pyramid + found + last + doubt + moved + shapes)
            .filter { it != 0 }
        if (textures.isNotEmpty()) GLES20.glDeleteTextures(textures.size, textures.toIntArray(), 0)
        val fbos = (intArrayOf(lumaFbo, outFbo, tornFbo, patchFbo) + pyramidFbos + foundFbos + lastFbos + doubtFbos + movedFbos)
            .filter { it != 0 }
        if (fbos.isNotEmpty()) GLES20.glDeleteFramebuffers(fbos.size, fbos.toIntArray(), 0)
        if (depth != 0) GLES20.glDeleteRenderbuffers(1, intArrayOf(depth), 0)
        if (mesh != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(mesh), 0)
        if (meshIndices != 0) GLES20.glDeleteBuffers(1, intArrayOf(meshIndices), 0)
        frames.fill(0); pyramid.fill(0); pyramidFbos.fill(0); shapes.fill(0)
        for (a in listOf(found, foundFbos, last, lastFbos, doubt, doubtFbos, moved, movedFbos)) a.fill(0)
        luma = 0; out = 0; lumaFbo = 0; outFbo = 0; torn = 0; tornFbo = 0; spare = 0; patchFbo = 0; zero = 0; depth = 0; mesh = 0; meshIndices = 0
    }

    private fun texture(id: Int, width: Int, height: Int) {
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, width, height, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
        clamp()
    }

    private fun clamp() {
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
    }

    private fun attach(fbo: Int, texture: Int, depth: Int = 0): Boolean {
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
        GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture, 0)
        if (depth != 0) GLES20.glFramebufferRenderbuffer(GLES20.GL_FRAMEBUFFER, GLES20.GL_DEPTH_ATTACHMENT, GLES20.GL_RENDERBUFFER, depth)
        return GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE
    }

    private fun bind(program: Int, name: String, unit: Int, texture: Int, smooth: Boolean = false) {
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        if (smooth) GLES30.glBindSampler(unit, linear)
        GLES20.glUniform1i(loc(program, name), unit)
    }

    private fun unbindSamplers() {
        for (unit in 0..4) GLES30.glBindSampler(unit, 0)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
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

    private fun build(fragment: String, name: String, vertex: String = VERTEX): Int {
        val vs = compile(GLES20.GL_VERTEX_SHADER, vertex, name)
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
