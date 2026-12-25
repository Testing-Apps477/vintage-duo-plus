package com.khumam.gbaduo.emu

import android.content.Context
import android.content.res.AssetManager
import android.opengl.GLES20
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.util.AttributeSet
import android.view.Surface
import android.view.SurfaceHolder
import android.util.Log
import android.os.Handler
import android.os.Looper
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.roundToInt
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.egl.EGLContext
import javax.microedition.khronos.egl.EGLDisplay
import javax.microedition.khronos.opengles.GL10

private const val TAG = "GameView"

/** Largest offscreen texture side for sharp scaling; anything bigger draws directly. */
private const val MAX_PRESCALE_SIDE = 4096

/** How long the game's frame takes to zoom between its two places when Wide view switches the picture's size. */
private const val ZOOM_NANOS = 340_000_000L

/** The picture height [TiltShift.maxRadius] is given for; the blur scales with the picture. */
private const val TILT_REFERENCE_HEIGHT = 960f

private const val EGL_CONTEXT_CLIENT_VERSION = 0x3098

/** Pixels compared to tell a new picture from a repeat of the last one (a game drawing at 20 or 30 fps repeats frames). */
private const val FINGERPRINT_SAMPLES = 1 shl 17

/** Parses and translates library shaders off the GL thread: one daemon thread shared by every [GameView], so none outlives its view. */
private val PREPARE_THREAD = Executors.newSingleThreadExecutor { Thread(it, "slang-prepare").apply { isDaemon = true } }

/** What a prepare for [path] gave: a plan handle, or 0 and [error]. */
private class Prepared(val path: String, val plan: Long, val error: String?)

/**
 * Blit of the emulator's RGBA8888 framebuffer in the chosen [AspectRatio], with a swappable post-process shader.
 * The picture is laid out as a [setVideoSize] game (240x160 for the GBA, 256x224 for the SNES and NES); the frame may be drawn at twice
 * that on either axis (SNES hi-res and interlaced frames), which only makes the texture sharper.
 */
class GameView(context: Context, attrs: AttributeSet? = null) : GLSurfaceView(context, attrs) {

    @Volatile var frameBuffer: ByteBuffer? = null
    private val renderer = Renderer(context.assets, ShaderLibrary.of(context).root)

    /** Call before setting [frameBuffer]; the size of the core's video output in pixels. */
    fun setVideoSize(width: Int, height: Int) {
        if (renderer.zoomTracking && renderer.videoSize != width to height) renderer.zoomRequested = true
        renderer.videoSize = width to height
    }

    /**
     * Thread-safe: while [enabled], a change of the picture's size (Wide view switching to or from the game's own
     * picture) zooms the game's frame from where it was to where it goes, easing in and out, instead of jumping.
     */
    fun setSizeZoom(enabled: Boolean) {
        renderer.zoomTracking = enabled
        if (!enabled) renderer.zoomRequested = false
    }

    init {
        setEGLContextClientVersion(2)   // the config chooser; the factory below asks for ES 3 first
        // Library (slang) shaders are translated to GLSL ES 3.x, so try an ES 3 context and fall back to ES 2 (built-in shaders only).
        setEGLContextFactory(object : EGLContextFactory {
            override fun createContext(egl: EGL10, display: EGLDisplay, config: EGLConfig): EGLContext {
                val es3 = egl.eglCreateContext(display, config, EGL10.EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 3, EGL10.EGL_NONE))
                if (es3 != null && es3 != EGL10.EGL_NO_CONTEXT) return es3
                return egl.eglCreateContext(display, config, EGL10.EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, 2, EGL10.EGL_NONE))
            }

            override fun destroyContext(egl: EGL10, display: EGLDisplay, context: EGLContext) {
                egl.eglDestroyContext(display, context)
            }
        })
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    // The last finished frame, copied out of the core's buffer: the core starts drawing the next frame into
    // [frameBuffer] while the GL thread may still be (or, after a setting change, again) uploading, which tore the picture.
    // Three copies, so neither thread waits on the other's work: the emu thread fills [back] with no lock held, then
    // swaps it with [ready]; the GL thread swaps [ready] into [glFrame] and uploads that with no lock held. The lock
    // only guards the swaps (the GPU upload used to hold it, and the emu thread waited for it every frame).
    private val frameLock = Any()
    private var back: ByteBuffer? = null       // emu thread only
    private var ready: ByteBuffer? = null      // under frameLock
    private var readyWidth = 0
    private var readyHeight = 0
    private var readyTextureWidth = 0
    private var readyTextureHeight = 0
    private var readySeq = 0L       // bumped for every frame the core finishes, so the GL thread uploads (and filters) each once
    private var readyDistinctSeq = 0L   // the last of those that wasn't a repeat of the one before, and when it came
    private var readyDistinctNanos = 0L
    private var readyDistinctChange = 1f  // how much of it changed (0 to 1)
    private var readySceneSeq = 0L      // the last different one that moved the scene, not only what is over it (see [SceneBeat])
    private var readySceneNanos = 0L
    // PS1 on SwanStation: how that scene moved since the one numbered readyMotionFrom (-1: not known). Handed over like
    // the frames are.
    private var backMotion: ByteBuffer? = null  // emu thread only
    private var readyMotion: ByteBuffer? = null
    private var readyMotionFrom = -1L
    private var motionSerial = 0                // emu thread only
    // The camera that frame was drawn with (N64 on GLideN64, see NativeCore.frameCamera), when readyDistinctCameraOk.
    private val readyDistinctCamera = FloatArray(CAMERA_VALUES)
    private var readyDistinctCameraOk = false

    // Frame smoothing (see [FrameSmoother]). The fingerprint is a sample of the last frame's pixels (emu thread only).
    @Volatile private var smoothing = false
    @Volatile private var smoothRate = 120f
    private var continuous = false      // under modeLock
    private val modeLock = Any()
    private val fingerprint = IntArray(FINGERPRINT_SAMPLES)
    private var fingerprintInts = 0
    private val postClock = SteadyClock()
    private val sceneBeat = if (Console.current == Console.PSX) SceneBeat() else null

    /**
     * A steadied clock for something that happens at a regular rate (the emulator's frames, the screen's refreshes):
     * each [tick] gives the time it should have happened at, so a thread woken a few milliseconds late doesn't make
     * the smoothed motion speed up and slow down. A gap far off the rate (a pause) starts it again.
     */
    class SteadyClock {
        private var last = 0L
        var period = 16_666_667L
            private set
        private var clock = 0L

        fun tick(now: Long = System.nanoTime()): Long {
            val gap = now - last
            if (last != 0L && gap in 2_000_000L..100_000_000L) period += (gap - period) / 16
            last = now
            val predicted = clock + period
            val error = now - predicted
            clock = if (clock == 0L || error > period * 3 || error < -period * 3) now else predicted + error / 8
            return clock
        }
    }

    /**
     * Frame smoothing on or off, at once and mid-game. While on, in-between pictures are drawn at up to [rate]
     * refreshes a second (60 or 120, as the screen allows) and [strength] (0 careful, 1 normal, 2 bold) is how readily
     * a found motion is trusted. Thread-safe.
     */
    fun setSmoothing(
        on: Boolean, rate: Int = 120, strength: Int = 1, sprites: Boolean = false, crisp: Boolean = false, camera: Boolean = false,
        aggressive: Boolean = false,
    ) {
        renderer.smoothAggressive = aggressive
        renderer.smoothStrength = strength
        renderer.smoothCrisp = crisp
        wantsCamera = on && camera && !sprites
        renderer.smoothSprites = sprites
        smoothRate = rate.toFloat()
        smoothing = on
        renderer.smoothRequested = on
        applyFrameRate()
        setContinuous(on)
        requestRender()
    }

    val smoothingOn: Boolean get() = smoothing

    /** 3D smoothing follows the game's own camera: the emu thread hands each frame's camera to [postFrame]. */
    @Volatile var wantsCamera = false
        private set

    /** Draw at every screen refresh (smoothing has in-between pictures to show) or only when a frame comes. */
    private fun setContinuous(on: Boolean) {
        synchronized(modeLock) {
            if (continuous == on) return
            continuous = on
        }
        renderMode = if (on) RENDERMODE_CONTINUOUSLY else RENDERMODE_WHEN_DIRTY
    }

    /** Asks the screen for [smoothRate] refreshes a second while smoothing is on (the Tab S9's 120 Hz), its own pick when off. */
    private fun applyFrameRate() {
        val surface = holder.surface ?: return
        if (!surface.isValid) return
        try {
            surface.setFrameRate(if (smoothing) smoothRate else 0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
        } catch (error: RuntimeException) {
            Log.w(TAG, "Couldn't ask for a screen rate", error)
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        super.surfaceCreated(holder)
        applyFrameRate()
    }

    /**
     * How much of [frame] ([bytes] long) differs from the frame this was last called with: 0 for none, 1 for all (or
     * a new size). Every pixel is compared up to FINGERPRINT_SAMPLES of them (any 2D console's whole frame), so a bar
     * that grows by one pixel counts; bigger frames by a spread-out sample.
     */
    private fun differs(frame: ByteBuffer, bytes: Int): Float {
        val ints = bytes / 4
        val resized = ints != fingerprintInts
        fingerprintInts = ints
        val stride = maxOf(1, (ints + FINGERPRINT_SAMPLES - 1) / FINGERPRINT_SAMPLES)
        var i = 0
        var k = 0
        var changed = 0
        while (k < FINGERPRINT_SAMPLES && i < ints) {
            val value = frame.getInt(i * 4)
            if (value != fingerprint[k]) {
                fingerprint[k] = value
                changed++
            }
            i += stride
            k++
        }
        return if (resized) 1f else changed.toFloat() / maxOf(1, k)
    }

    /**
     * Call from the emu thread after each frame, with the size the core drew it at ([NativeCore.frameWidth] x
     * [NativeCore.frameHeight]); keeps a copy of it and schedules a redraw on the GL thread.
     */
    /**
     * Call from the emu thread after a frame whose picture is the same as the last one posted (N64), instead of
     * [postFrame]: nothing is copied, but the clock that times the pictures keeps its frame-by-frame beat.
     */
    fun frameRepeated() {
        postClock.tick()
    }

    fun postFrame(textureWidth: Int, textureHeight: Int, camera: FloatArray? = null, age: Int = 0) {
        val source = frameBuffer
        val (width, height) = renderer.videoSize
        val bytes = textureWidth * textureHeight * 4
        if (source != null && bytes > 0 && bytes <= source.capacity()) {
            val copy = back?.takeIf { it.capacity() >= bytes }
                ?: ByteBuffer.allocateDirect(source.capacity()).order(ByteOrder.nativeOrder())
            // Only this thread reads [frameBuffer], so its position and limit are set directly (no view per frame).
            source.clear()
            source.limit(bytes)
            copy.clear()
            copy.put(source)
            copy.clear()
            source.clear()
            val smooth = smoothing
            val change = if (smooth) differs(copy, bytes) else 1f
            val distinct = change > 0f
            val beat = if (smooth) sceneBeat?.tick(change) else null
            val scene = if (beat != null) beat == SceneBeat.Kind.SCENE else distinct
            var moved = false
            if (smooth && scene && sceneBeat != null && !renderer.smoothSprites) {
                val motion = backMotion ?: ByteBuffer.allocateDirect(SCENE_MOTION_BYTES).also { backMotion = it }
                val serial = NativeCore.sceneMotion(motion)
                // One scene on from the last posted: exactly what happened between the two pictures.
                moved = serial != 0 && serial == motionSerial + 1
                motionSerial = serial
            }
            // [age]: how many frames ago the game drew it (N64 pictures come back from the GPU a frame or two late,
            // not always the same): timed by when it was drawn, so the smoothing plays the game at an even speed.
            val now = postClock.tick() - age * postClock.period
            synchronized(frameLock) {
                back = ready
                ready = copy
                readyWidth = width
                readyHeight = height
                readyTextureWidth = textureWidth
                readyTextureHeight = textureHeight
                readySeq++
                if (distinct) {
                    readyDistinctSeq = readySeq
                    readyDistinctNanos = now
                    readyDistinctChange = change
                    readyDistinctCameraOk = camera != null
                    if (camera != null) camera.copyInto(readyDistinctCamera, 0, 0, CAMERA_VALUES)
                }
                if (scene) {
                    readyMotionFrom = if (moved) readySceneSeq else -1L
                    if (moved) backMotion = readyMotion.also { readyMotion = backMotion }
                    readySceneSeq = readySeq
                    readySceneNanos = now
                }
            }
            if (smooth && distinct) setContinuous(true)
        }
        requestRender()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        renderer.discardPrepared()
    }

    /**
     * Where ([x], [y]) in this view lands on the picture drawn now, as fractions of its width and height (0..1 inside it;
     * outside it they run past). Null before the first layout. Any thread: the DS touch screen maps the stylus with it.
     */
    fun pictureFraction(x: Float, y: Float): android.graphics.PointF? {
        val surfaceW = renderer.surfaceWidth.takeIf { it > 0 } ?: width
        val surfaceH = renderer.surfaceHeight.takeIf { it > 0 } ?: height
        if (surfaceW <= 0 || surfaceH <= 0) return null
        val (videoW, videoH) = renderer.videoSize
        val size = renderer.fitFor(videoW, videoH, surfaceW, surfaceH)
        if (size.width <= 0 || size.height <= 0) return null
        val left = (surfaceW - size.width) / 2f
        val top = (surfaceH - size.height) / 2f
        // The surface is the view's own size; scale anyway in case it is not yet.
        val sx = x * surfaceW / width.coerceAtLeast(1)
        val sy = y * surfaceH / height.coerceAtLeast(1)
        return android.graphics.PointF((sx - left) / size.width, (sy - top) / size.height)
    }

    /** Thread-safe; the switch happens on the GL thread before the next frame draws. */
    fun setShader(choice: ShaderChoice) {
        renderer.pendingChoice = choice
        requestRender()
    }

    /** Called on the main thread with the first error line when a library shader could not be loaded; the previous shader stays. */
    @Volatile var onShaderError: ((String) -> Unit)? = null

    /** Thread-safe; read by the GL thread on the next frame. */
    fun setColorCorrection(correction: ColorCorrection) {
        renderer.colorMode = correction.mode
        requestRender()
    }

    /** The surface's size in pixels (0 x 0 until it exists), for [WideView]. Thread-safe. */
    val surfaceSize: Pair<Int, Int> get() = renderer.surfaceWidth to renderer.surfaceHeight

    /** [surfaceSize]'s parts, for the emu thread's every-frame check (no Pair per frame). Thread-safe. */
    val surfaceWidth: Int get() = renderer.surfaceWidth
    val surfaceHeight: Int get() = renderer.surfaceHeight

    val integerScaling: Boolean get() = renderer.integerScale

    val aspectRatio: AspectRatio get() = renderer.aspect

    /** Thread-safe; read by the GL thread on the next frame. */
    fun setIntegerScaling(enabled: Boolean) {
        renderer.integerScale = enabled
        requestRender()
    }

    /** Thread-safe: shows the picture in [aspect] instead of the chosen one (null: the chosen one). Used by wide view. */
    fun setAspectOverride(aspect: AspectRatio?) {
        renderer.aspectOverride = aspect
        requestRender()
    }

    /** Thread-safe; read by the GL thread on the next frame. */
    fun setAspectRatio(aspect: AspectRatio) {
        renderer.aspect = aspect
        requestRender()
    }

    /** Thread-safe; read by the GL thread on the next frame. */
    fun setTiltShift(tilt: TiltShift) {
        renderer.tiltShift = tilt
        requestRender()
    }

    /** The richer, warmer colour grade on the plain picture. Thread-safe; read by the GL thread on the next frame. */
    fun setAmbient(on: Boolean) {
        renderer.ambient = on
        requestRender()
    }

    /** Where the game's floor is (game pixels, see [NativeCore.layerWorld]), so the clouds stay put on it. Thread-safe. */
    fun setWorld(x: Int, y: Int) {
        renderer.worldX = x
        renderer.worldY = y
    }

    /** The pack's look while Ambient is on (game.lua's `ambient()`), or null: the plain picture. Thread-safe. */
    fun setLook(look: AmbientLook?) {
        renderer.look = look
        requestRender()
    }

    /** The frame's alpha is the layer probe's depth map: the ambient light uses it. Thread-safe. */
    fun setDepthLighting(on: Boolean) {
        renderer.depthLighting = on
        requestRender()
    }

    private inner class Renderer(private val assets: AssetManager, private val libraryRoot: File) : GLSurfaceView.Renderer {
        @Volatile var pendingChoice: ShaderChoice = ShaderChoice.OFF
        @Volatile var es3 = false
        @Volatile var colorMode = 0f
        @Volatile var ambient = false
        @Volatile var look: AmbientLook? = null
        @Volatile var depthLighting = false
        @Volatile var worldX = 0
        @Volatile var worldY = 0
        private val startNanos = System.nanoTime()
        @Volatile var integerScale = false
        @Volatile var aspect = AspectRatio.ORIGINAL
        @Volatile var aspectOverride: AspectRatio? = null
        @Volatile var tiltShift = TiltShift.OFF
        @Volatile var videoSize: Pair<Int, Int> = Console.current.frameWidth to Console.current.frameHeight
        @Volatile var zoomTracking = false
        @Volatile var zoomRequested = false
        @Volatile var smoothRequested = false
        @Volatile var smoothStrength = 1
        @Volatile var smoothAggressive = false // 3D: the test look that smooths over everything (see FrameSmoother.aggressive)
        @Volatile var smoothCrisp = false    // 3D: the nearer real frame wherever a guess is unsure (see FrameSmoother.crisp)
        @Volatile var smoothSprites = false  // a 2D game's own smoothing (see [SpriteSmoother]) instead of the 3D one

        private val smoother3d = FrameSmoother()
        private val smoother2d = SpriteSmoother()
        private var smoothingSprites = false // which of the two holds the frames now
        private var smoothedSeq = -1L    // the different frame the smoother has last been given
        private var smoothedSceneSeq = -1L
        private var smoothActive = false
        private var smoothKey = -2L     // counts down per smoothed picture, so the library chain filters each one
        private var glDistinctSeq = 0L
        private var glDistinctNanos = 0L
        private var glDistinctChange = 1f
        private var glSceneSeq = 0L
        private var glSceneNanos = 0L
        private var glMotion: ByteBuffer? = null
        private var glMotionFrom = -1L
        private val glDistinctCamera = FloatArray(CAMERA_VALUES)
        private var glDistinctCameraOk = false
        private val drawClock = SteadyClock()

        // Size of the frame onDrawFrame last uploaded (GL thread only).
        private var frameWidth = 0
        private var frameHeight = 0

        // Which frame [texture] holds and the size its storage was given: a redraw with no new frame (a setting, the zoom,
        // a paused game) uploads nothing, and a new frame of the same size goes in with glTexSubImage2D.
        private var uploadedSeq = -1L
        private var uploadedWidth = 0
        private var uploadedHeight = 0

        // The frame this thread owns (taken from [ready]); it stays here, so a new GL context can upload it again.
        private var glFrame: ByteBuffer? = null
        private var glWidth = 0
        private var glHeight = 0
        private var glTextureWidth = 0  // the frame's own size: up to twice [glWidth] x [glHeight] (SNES hi-res, interlace)
        private var glTextureHeight = 0
        private var glSeq = 0L

        // The zoom: the game frame's rectangle (x, y, width, height in GL window pixels) as last shown, and the
        // animation from [zoomFrom] to wherever it should be now, drawn through an offscreen picture the size of the screen.
        private var shownRect: FloatArray? = null
        private var zoomFrom = FloatArray(4)
        private var zoomStart = 0L
        private var zooming = false
        private var composeProgram = 0
        private var composePositionHandle = 0
        private var composeTexture = 0
        private var composeFbo = 0
        private var composeWidth = 0
        private var composeHeight = 0

        // The last screen shown while the picture was a Wide view one, kept to zoom out of when the game's own picture takes over.
        private var snapTexture = 0
        private var snapWidth = 0
        private var snapHeight = 0
        private var snapValid = false
        private var lastWasWide = false
        private var zoomingIn = false

        private var activeShader: ShaderPreset? = null
        private var pipeline: LibretroShaderRenderer? = null
        private var activeChoice: ShaderChoice? = null

        // The library shader chain (native). prepare runs off the GL thread; instantiate and render on it.
        private var chain = 0L
        private var chainTexture = 0
        private var chainWidth = 0
        private var chainHeight = 0
        private var chainFrame = 0
        private var chainActive = false
        private var chainSeq = -1L          // the frame [chainTexture] shows; -1: none yet (a new chain)
        private var preparingPath: String? = null
        private val prepared = AtomicReference<Prepared?>(null)
        private val mainHandler = Handler(Looper.getMainLooper())
        private var program = 0
        private var texture = 0
        private var positionHandle = 0
        private var texSizeHandle = -1
        private var colorModeHandle = -1
        private var ambientHandle = -1
        private var lookHandle = -1
        private var ambientLookHandle = -1
        private var viewHandle = -1
        private val viewport = IntArray(4)
        private var blitProgram = 0
        private var blitPositionHandle = 0
        private var blitSrcSizeHandle = -1
        private var blitDstSizeHandle = -1
        private var prescaleTexture = 0
        private var prescaleFbo = 0
        private var prescaleWidth = 0
        private var prescaleHeight = 0
        private var prescaleReady = false
        private var tiltProgram = 0
        private var ambientProgram = 0
        private var ambientPositionHandle = 0
        private var ambientPixelHandle = -1
        private var ambientDepthHandle = -1
        private var ambientGameLumaHandle = -1
        private var ambientWorldHandle = -1
        private var ambientTimeHandle = -1
        private var tiltPositionHandle = 0
        private var tiltAxisHandle = -1
        private var tiltRadiusHandle = -1
        private var tiltFocusHandle = -1
        private val tiltTextures = IntArray(2)
        private val tiltFbos = IntArray(2)
        private var tiltWidth = 0
        private var tiltHeight = 0
        private var tiltReady = false
        @Volatile var surfaceWidth = 0
        @Volatile var surfaceHeight = 0
        private lateinit var vertexBuffer: FloatBuffer

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            // A new GL context: the old chain's objects are gone with the old one. Free it before creating anything here,
            // so deleting its stale names cannot touch a new object, and let the choice be applied again.
            if (chain != 0L) SlangChain.abandon(chain)
            chain = 0L
            chainSeq = -1L
            uploadedSeq = -1L
            smoother3d.contextLost()
            smoother2d.contextLost()
            smoothedSeq = -1L
            smoothActive = false
            uploadedWidth = 0
            uploadedHeight = 0
            chainTexture = 0
            chainWidth = 0
            chainHeight = 0
            activeChoice = null
            preparingPath = null
            val major = IntArray(1)
            GLES20.glGetIntegerv(GLES30.GL_MAJOR_VERSION, major, 0)
            GLES20.glGetError()
            es3 = major[0] >= 3

            // Previous GL objects belong to the lost context.
            pipeline = null
            program = 0
            val textures = IntArray(1)
            GLES20.glGenTextures(1, textures, 0)
            texture = textures[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)

            // Clip-space quad; each preset's vertex shader derives texCoord from `position` itself.
            val values = floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)
            vertexBuffer = ByteBuffer.allocateDirect(values.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(values); position(0) }

            applyShader(ShaderPreset.OFF)
            setUpPrescale()
            setUpTilt()
            setUpCompose()
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            surfaceWidth = width
            surfaceHeight = height
        }

        /**
         * The picture's size on this surface: the chosen [AspectRatio], "Original" being the console's screen shape (4:3
         * for the SNES, NES and DS) or, for the GBA and GB, the game's own pixel grid.
         */
        private fun fit(videoWidth: Int, videoHeight: Int): ViewportSize = fitFor(videoWidth, videoHeight, surfaceWidth, surfaceHeight)

        fun fitFor(videoWidth: Int, videoHeight: Int, surfaceW: Int, surfaceH: Int): ViewportSize {
            val console = Console.current
            val tv = console.displayAspect
            val chosen = AspectRatio.forConsole(aspectOverride ?: aspect, console)
            return if (tv == null) ScreenFit.viewport(surfaceW, surfaceH, videoWidth, videoHeight, chosen, integerScale)
            else ScreenFit.viewport(
                surfaceW, surfaceH, videoWidth, videoHeight, chosen, integerScale,
                originalShape = tv * videoWidth / console.frameWidth * console.frameHeight / videoHeight,
            )
        }

        /** Viewport in the chosen [AspectRatio] (whole-number scaled if enabled), centered; black bars on the rest. */
        private fun applyViewport(videoWidth: Int, videoHeight: Int) {
            val (width, height) = fit(videoWidth, videoHeight)
            GLES20.glViewport((surfaceWidth - width) / 2, (surfaceHeight - height) / 2, width, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            FrameStats.draw(System.nanoTime(), (1_000_000_000.0 / (if (smoothRequested) smoothRate else 60f)).toLong(), smoothRequested)
            updateShader()

            var videoWidth: Int
            var videoHeight: Int
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            synchronized(frameLock) {
                // Take the newest finished frame; the one this thread held goes back for the emu thread to refill.
                if (readySeq != glSeq && ready != null) {
                    val newest = ready
                    ready = glFrame
                    glFrame = newest
                    glWidth = readyWidth
                    glHeight = readyHeight
                    glTextureWidth = readyTextureWidth
                    glTextureHeight = readyTextureHeight
                    glSeq = readySeq
                    glDistinctSeq = readyDistinctSeq
                    glDistinctNanos = readyDistinctNanos
                    glDistinctChange = readyDistinctChange
                    if (glSceneSeq != readySceneSeq) {
                        glMotionFrom = readyMotionFrom
                        if (glMotionFrom >= 0) glMotion = readyMotion.also { readyMotion = glMotion }
                    }
                    glSceneSeq = readySceneSeq
                    glSceneNanos = readySceneNanos
                    glDistinctCameraOk = readyDistinctCameraOk
                    if (glDistinctCameraOk) readyDistinctCamera.copyInto(glDistinctCamera)
                }
            }
            val buffer = glFrame ?: return
            // The game's size, for where and how big the picture goes; the texture's, for drawing it.
            videoWidth = glWidth
            videoHeight = glHeight
            val textureWidth = glTextureWidth
            val textureHeight = glTextureHeight
            if (videoWidth <= 0 || videoHeight <= 0 || textureWidth <= 0 || textureHeight <= 0) return
            if (glSeq != uploadedSeq) {
                buffer.clear()
                if (textureWidth == uploadedWidth && textureHeight == uploadedHeight) {
                    GLES20.glTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, textureWidth, textureHeight, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer)
                } else {
                    GLES20.glTexImage2D(
                        GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, textureWidth, textureHeight, 0,
                        GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buffer,
                    )
                    uploadedWidth = textureWidth
                    uploadedHeight = textureHeight
                }
                uploadedSeq = glSeq
            }
            frameWidth = videoWidth
            frameHeight = videoHeight

            // Frame smoothing: each different frame goes to the smoother, and what it draws for now stands in for
            // the game's texture for the rest of this picture (shaders, sharp scaling, ambient all see it).
            val raw = texture
            var pictureSeq = uploadedSeq
            if (smoothRequested && es3) {
                val sprites = smoothSprites
                if (sprites != smoothingSprites) {
                    // Switched between the 2D and 3D smoothing: the other starts from the next frame.
                    if (smoothingSprites) smoother2d.reset() else smoother3d.reset()
                    smoothingSprites = sprites
                    smoothedSeq = -1L
                }
                if (glDistinctSeq != smoothedSeq) {
                    smoothedSeq = glDistinctSeq
                    // A scene this thread never got to draw is still in the picture that followed it.
                    val scene = glSceneSeq != smoothedSceneSeq
                    val motion = glMotion.takeIf { glMotionFrom >= 0 && glMotionFrom == smoothedSceneSeq }
                    smoothedSceneSeq = glSceneSeq
                    smoothActive = if (sprites) {
                        smoother2d.strength = smoothStrength
                        smoother2d.push(buffer, textureWidth, textureHeight, glDistinctNanos)
                    } else {
                        smoother3d.strength = smoothStrength
                        smoother3d.crisp = smoothCrisp
                        smoother3d.aggressive = smoothAggressive
                        if (scene) smoother3d.push(buffer, textureWidth, textureHeight, glSceneNanos, glDistinctCamera.takeIf { glDistinctCameraOk }, motion)
                        else smoother3d.overlay(buffer, textureWidth, textureHeight, glDistinctNanos)
                    }
                    if (sprites || scene) FrameStats.smoothPush()
                }
                val now = drawClock.tick()
                val smoothed = if (!smoothActive) 0 else if (sprites) smoother2d.render(now) else smoother3d.render(now)
                val idle = if (sprites) smoother2d.idle(now) else smoother3d.idle(now)
                if (smoothed != 0) {
                    texture = smoothed
                    pictureSeq = smoothKey--
                }
                if (!smoothActive || idle) setContinuous(false)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            } else if (smoothedSeq != -1L) {
                smoother3d.reset()
                smoother2d.reset()
                smoothedSeq = -1L
                smoothActive = false
            }
            try {
                drawPictureFrame(videoWidth, videoHeight, textureWidth, textureHeight, pictureSeq)
            } finally {
                texture = raw
            }
        }

        private fun drawPictureFrame(videoWidth: Int, videoHeight: Int, textureWidth: Int, textureHeight: Int, pictureSeq: Long) {
            val size = fit(videoWidth, videoHeight)
            runChain(textureWidth, textureHeight, size, pictureSeq)
            val x = (surfaceWidth - size.width) / 2
            val y = (surfaceHeight - size.height) / 2
            val frameRect = frameRect(x, y, size, videoWidth, videoHeight)
            val animated = zoomRect(frameRect)
            val target = if (animated != null && sizeCompose()) composeFbo else 0
            if (target != 0) {
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, target)
                GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            }
            // A picture that isn't a whole-number multiple of the game would get rows and columns of uneven
            // width, and a linear shrink makes edges pop between sharp and soft as it scrolls. Draw it at a whole multiple
            // first and shrink that by exact area, so pixel edges stay crisp and move smoothly.
            val tilt = tiltShift
            val shadows = ambient && look?.lit == true && ambientProgram != 0
            if ((tilt != TiltShift.OFF || shadows) && sizeTilt(size.width, size.height)) {
                // Picture into an offscreen texture; then the ambient shadows (when on), then blurred sideways and up-down
                // (when tilt-shift is on) onto the screen.
                drawPicture(tiltFbos[0], 0, 0, size, textureWidth, textureHeight)
                var from = 0 // which of the two offscreen textures holds the picture now
                if (shadows) {
                    val last = tilt == TiltShift.OFF
                    ambientPass(tiltTextures[from], if (last) target else tiltFbos[1 - from], if (last) x else 0, if (last) y else 0, size, textureWidth, textureHeight)
                    if (!last) from = 1 - from
                }
                if (tilt != TiltShift.OFF) {
                    val radius = tilt.maxRadius * size.height / TILT_REFERENCE_HEIGHT
                    tiltPass(tiltTextures[from], tiltFbos[1 - from], 0, 0, size, 1f, 0f, radius, tilt.focus)
                    tiltPass(tiltTextures[1 - from], target, x, y, size, 0f, 1f, radius, tilt.focus)
                }
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            } else {
                drawPicture(target, x, y, size, textureWidth, textureHeight)
            }
            if (target != 0 && animated != null) {
                if (zoomingIn) drawSnapshotZoomed(animated)
                composeZoomed(animated, frameRect, x, y, size)
            }
            shownRect = animated ?: frameRect
            lastWasWide = pictureIsWide()
            if (zoomTracking && lastWasWide) saveSnapshot()
        }

        private fun pictureIsWide(): Boolean {
            return frameWidth > Console.current.frameWidth || frameHeight > Console.current.frameHeight
        }

        /** The screen as it is now, kept (only while a Wide view picture is up) for a zoom back out of it. */
        private fun saveSnapshot() {
            if (snapTexture == 0 || surfaceWidth <= 0 || surfaceHeight <= 0) return
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, snapTexture)
            if (snapWidth != surfaceWidth || snapHeight != surfaceHeight) {
                GLES20.glTexImage2D(
                    GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGB, surfaceWidth, surfaceHeight, 0,
                    GLES20.GL_RGB, GLES20.GL_UNSIGNED_BYTE, null,
                )
                snapWidth = surfaceWidth
                snapHeight = surfaceHeight
            }
            GLES20.glCopyTexSubImage2D(GLES20.GL_TEXTURE_2D, 0, 0, 0, 0, 0, surfaceWidth, surfaceHeight)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            snapValid = true
        }

        /** The saved screen, moved and scaled so the frame it showed lands on [now]: the old margins zoom away with it. */
        private fun drawSnapshotZoomed(now: FloatArray) {
            val scaleX = now[2] / zoomFrom[2]
            val scaleY = now[3] / zoomFrom[3]
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(
                (now[0] - zoomFrom[0] * scaleX).roundToInt(), (now[1] - zoomFrom[1] * scaleY).roundToInt(),
                (surfaceWidth * scaleX).roundToInt(), (surfaceHeight * scaleY).roundToInt(),
            )
            GLES20.glUseProgram(composeProgram)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, snapTexture)
            drawQuad(composePositionHandle)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        }

        /** Where the game's own 240x160 frame sits on the screen: all of the picture, or the middle of a Wide view one. */
        private fun frameRect(x: Int, y: Int, size: ViewportSize, videoWidth: Int, videoHeight: Int): FloatArray {
            val fullW = size.width.toFloat()
            val fullH = size.height.toFloat()
            return floatArrayOf(
                x + fullW * ((videoWidth - Console.current.frameWidth).coerceAtLeast(0) / 2) / videoWidth,
                y + fullH * ((videoHeight - Console.current.frameHeight).coerceAtLeast(0) / 2) / videoHeight,
                fullW * minOf(Console.current.frameWidth, videoWidth) / videoWidth,
                fullH * minOf(Console.current.frameHeight, videoHeight) / videoHeight,
            )
        }

        /** While a zoom runs: where the frame is now, easing from where it was to [to]; null when nothing is zooming. */
        private fun zoomRect(to: FloatArray): FloatArray? {
            val shown = shownRect
            if (zoomRequested) {
                zoomRequested = false
                if (shown != null && zoomTracking && surfaceWidth > 0 && surfaceHeight > 0) {
                    zoomFrom = shown.copyOf()
                    zoomStart = System.nanoTime()
                    zooming = true
                    zoomingIn = lastWasWide && !pictureIsWide() && snapValid
                }
            }
            if (!zooming) return null
            val t = (System.nanoTime() - zoomStart).toFloat() / ZOOM_NANOS
            if (t >= 1f) {
                zooming = false
                zoomingIn = false
                return null
            }
            // Ease in and out (cubic): slow away from the old place, quick through the middle, slow into the new one.
            val e = if (t < 0.5f) 4f * t * t * t else 1f - (-2f * t + 2f).let { it * it * it } / 2f
            return FloatArray(4) { zoomFrom[it] + (to[it] - zoomFrom[it]) * e }
        }

        /**
         * The finished picture (offscreen, the size of the screen) onto the screen, moved so its frame lands on [now].
         * Only the picture's own rectangle ([x], [y], [size] in the offscreen picture) is drawn, so what is behind it shows around it.
         */
        private fun composeZoomed(now: FloatArray, final: FloatArray, x: Int, y: Int, size: ViewportSize) {
            val scaleX = now[2] / final[2]
            val scaleY = now[3] / final[3]
            val originX = now[0] - final[0] * scaleX
            val originY = now[1] - final[1] * scaleY
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glViewport(
                originX.roundToInt(), originY.roundToInt(),
                (surfaceWidth * scaleX).roundToInt(), (surfaceHeight * scaleY).roundToInt(),
            )
            GLES20.glEnable(GLES20.GL_SCISSOR_TEST)
            GLES20.glScissor(
                (originX + x * scaleX).roundToInt(), (originY + y * scaleY).roundToInt(),
                (size.width * scaleX).roundToInt(), (size.height * scaleY).roundToInt(),
            )
            GLES20.glUseProgram(composeProgram)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, composeTexture)
            drawQuad(composePositionHandle)
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        }

        /** Gives the offscreen picture the screen's size; false (no zoom) when the GPU won't render into it. */
        private fun sizeCompose(): Boolean {
            if (composeProgram == 0) return false
            if (composeWidth == surfaceWidth && composeHeight == surfaceHeight) return true
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, composeTexture)
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, surfaceWidth, surfaceHeight, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
            )
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, composeFbo)
            GLES20.glFramebufferTexture2D(
                GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, composeTexture, 0,
            )
            val complete = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            if (!complete) {
                Log.e(TAG, "Offscreen ${surfaceWidth}x$surfaceHeight not renderable, no zoom")
                composeProgram = 0
                return false
            }
            composeWidth = surfaceWidth
            composeHeight = surfaceHeight
            return true
        }

        private fun setUpCompose() {
            composeWidth = 0
            composeHeight = 0
            zooming = false
            composeProgram = runCatching { buildProgram("shaders/compose/vertex.glsl", "shaders/compose/fragment.glsl", "compose") }
                .getOrElse { error ->
                    Log.e(TAG, "Failed to build compose shader, no zoom", error)
                    return
                }
            composePositionHandle = GLES20.glGetAttribLocation(composeProgram, "position")
            GLES20.glUseProgram(composeProgram)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(composeProgram, "tex"), 0)
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            composeTexture = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, composeTexture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glGenFramebuffers(1, ids, 0)
            composeFbo = ids[0]
            GLES20.glGenTextures(1, ids, 0)
            snapTexture = ids[0]
            snapWidth = 0
            snapHeight = 0
            snapValid = false
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, snapTexture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        }

        /** The game picture, [size] big, with its corner at ([x], [y]) of framebuffer [fbo] (0: the screen). */
        private fun drawPicture(fbo: Int, x: Int, y: Int, size: ViewportSize, videoWidth: Int, videoHeight: Int) {
            // The official viewport/tilt pipeline owns the destination. Advanced
            // shaders must render into it, including tilt's offscreen target.
            val advanced = pipeline
            if (advanced != null) {
                try {
                    advanced.draw(texture, videoWidth, videoHeight, size.width, size.height, colorMode, fbo, x, y)
                    return
                } catch (error: Exception) {
                    Log.e(TAG, "Shader pipeline failed, reverting to Off", error)
                    GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
                    applyShader(ShaderPreset.OFF)
                    activeChoice = ShaderChoice.OFF
                    pendingChoice = ShaderChoice.OFF
                    GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
                }
            }
            // The library chain already drew the picture at the viewport's size: show it 1:1, no whole-number prescale.
            // Integer scaling of a hi-res frame can still be an odd multiple of the 256-wide game: half a texel per column.
            // The handhelds' frames are always the game's size, so integer scaling is already sharp there.
            val sharp = !chainActive && prescaleReady && (Console.current.tvConsole || !integerScale) &&
                !ScreenFit.isWholeNumber(size, videoWidth, videoHeight)
            if (sharp && drawPrescaled(fbo, size, x, y, videoWidth, videoHeight)) return

            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glViewport(x, y, size.width, size.height)
            if (chainActive) GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, chainTexture)
            drawGame(videoWidth, videoHeight)
            if (chainActive) GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
        }

        /** The ambient shadows: [source] drawn into [fbo] (0: the screen) at ([x], [y]) with soft shadows thrown from its dark outlines. */
        private fun ambientPass(source: Int, fbo: Int, x: Int, y: Int, size: ViewportSize, videoWidth: Int, videoHeight: Int) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glViewport(x, y, size.width, size.height)
            GLES20.glUseProgram(ambientProgram)
            GLES20.glUniform2f(ambientPixelHandle, 1f / videoWidth, 1f / videoHeight)
            GLES20.glUniform1f(ambientDepthHandle, if (depthLighting) 1f else 0f)
            GLES20.glUniform1f(ambientGameLumaHandle, if (chainActive) 1f else 0f)
            look?.let { GLES20.glUniform4fv(ambientLookHandle, 4, it.light, 0) }
            GLES20.glUniform2f(ambientWorldHandle, worldX.toFloat(), worldY.toFloat())
            GLES20.glUniform1f(ambientTimeHandle, ((System.nanoTime() - startNanos) / 1_000_000L % 3_600_000L) / 1000f)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE1)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture) // the game's own frame, its alpha the depth
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, source)
            drawQuad(ambientPositionHandle)
        }

        /** Blurs [source] along ([axisX], [axisY]) into [fbo] (0: the screen) at ([x], [y]). */
        private fun tiltPass(source: Int, fbo: Int, x: Int, y: Int, size: ViewportSize, axisX: Float, axisY: Float, radius: Float, focus: Float) {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)
            GLES20.glViewport(x, y, size.width, size.height)
            GLES20.glUseProgram(tiltProgram)
            GLES20.glUniform2f(tiltAxisHandle, axisX / size.width, axisY / size.height)
            GLES20.glUniform1f(tiltRadiusHandle, radius)
            GLES20.glUniform1f(tiltFocusHandle, focus)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, source)
            drawQuad(tiltPositionHandle)
        }

        /** The chosen shader over the whole viewport; the game texture must be bound. */
        private fun drawGame(videoWidth: Int, videoHeight: Int) {
            GLES20.glUseProgram(program)
            if (colorModeHandle >= 0) {
                GLES20.glUniform1f(colorModeHandle, colorMode)
            }
            val graded = if (ambient) look else null
            if (ambientHandle >= 0) {
                GLES20.glUniform1f(ambientHandle, if (graded != null) 1f else 0f)
            }
            if (lookHandle >= 0 && graded != null) {
                GLES20.glUniform4fv(lookHandle, 3, graded.grade, 0)
            }
            if (viewHandle >= 0 && graded != null) {
                GLES20.glGetIntegerv(GLES20.GL_VIEWPORT, viewport, 0)
                GLES20.glUniform4f(viewHandle, viewport[0].toFloat(), viewport[1].toFloat(), viewport[2].toFloat(), viewport[3].toFloat())
            }
            if (texSizeHandle >= 0) {
                GLES20.glUniform2f(texSizeHandle, videoWidth.toFloat(), videoHeight.toFloat())
            }
            drawQuad(positionHandle)
        }

        private fun drawQuad(handle: Int) {
            GLES20.glEnableVertexAttribArray(handle)
            GLES20.glVertexAttribPointer(handle, 2, GLES20.GL_FLOAT, false, 0, vertexBuffer)
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        }

        /** Game at a whole multiple of its size into an offscreen texture, then area-averaged onto the screen. False: couldn't. */
        private fun drawPrescaled(fbo: Int, size: ViewportSize, x: Int, y: Int, videoWidth: Int, videoHeight: Int): Boolean {
            val (width, height) = if (Console.current.tvConsole) ScreenFit.prescaleSize(size, videoWidth, videoHeight)
            else ScreenFit.prescale(size, videoWidth, videoHeight).let { ViewportSize(videoWidth * it, videoHeight * it) }
            if (width > MAX_PRESCALE_SIDE || height > MAX_PRESCALE_SIDE || !sizePrescale(width, height)) return false

            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prescaleFbo)
            GLES20.glViewport(0, 0, width, height)
            drawGame(videoWidth, videoHeight)
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, fbo)

            GLES20.glViewport(x, y, size.width, size.height)
            GLES20.glUseProgram(blitProgram)
            GLES20.glUniform2f(blitSrcSizeHandle, width.toFloat(), height.toFloat())
            GLES20.glUniform2f(blitDstSizeHandle, size.width.toFloat(), size.height.toFloat())
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, prescaleTexture)
            drawQuad(blitPositionHandle)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            return true
        }

        private fun setUpPrescale() {
            prescaleReady = false
            prescaleWidth = 0
            prescaleHeight = 0
            blitProgram = runCatching { buildProgram("shaders/blit/vertex.glsl", "shaders/blit/fragment.glsl", "blit") }
                .getOrElse { error ->
                    Log.e(TAG, "Failed to build blit shader, sharp scaling off", error)
                    return
                }
            blitPositionHandle = GLES20.glGetAttribLocation(blitProgram, "position")
            GLES20.glUseProgram(blitProgram)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(blitProgram, "tex"), 0)
            blitSrcSizeHandle = GLES20.glGetUniformLocation(blitProgram, "srcSize")
            blitDstSizeHandle = GLES20.glGetUniformLocation(blitProgram, "dstSize")

            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            prescaleTexture = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, prescaleTexture)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glGenFramebuffers(1, ids, 0)
            prescaleFbo = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            prescaleReady = true
        }

        private fun setUpTilt() {
            tiltReady = false
            tiltWidth = 0
            tiltHeight = 0
            tiltProgram = runCatching { buildProgram("shaders/tilt/vertex.glsl", "shaders/tilt/fragment.glsl", "tilt") }
                .getOrElse { error ->
                    Log.e(TAG, "Failed to build tilt-shift shader, blur off", error)
                    return
                }
            tiltPositionHandle = GLES20.glGetAttribLocation(tiltProgram, "position")
            GLES20.glUseProgram(tiltProgram)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(tiltProgram, "tex"), 0)
            tiltAxisHandle = GLES20.glGetUniformLocation(tiltProgram, "axis")
            tiltRadiusHandle = GLES20.glGetUniformLocation(tiltProgram, "maxRadius")
            tiltFocusHandle = GLES20.glGetUniformLocation(tiltProgram, "focus")

            GLES20.glGenTextures(2, tiltTextures, 0)
            GLES20.glGenFramebuffers(2, tiltFbos, 0)
            for (texId in tiltTextures) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texId)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            }
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            tiltReady = true
            setUpAmbient()
        }

        private fun setUpAmbient() {
            ambientProgram = runCatching { buildProgram("shaders/tilt/vertex.glsl", "shaders/ambient/fragment.glsl", "ambient") }
                .getOrElse { error ->
                    Log.e(TAG, "Failed to build ambient shadow shader, shadows off", error)
                    0
                }
            if (ambientProgram == 0) return
            ambientPositionHandle = GLES20.glGetAttribLocation(ambientProgram, "position")
            GLES20.glUseProgram(ambientProgram)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(ambientProgram, "tex"), 0)
            ambientPixelHandle = GLES20.glGetUniformLocation(ambientProgram, "pixel")
            GLES20.glUniform1i(GLES20.glGetUniformLocation(ambientProgram, "depthTex"), 1)
            ambientDepthHandle = GLES20.glGetUniformLocation(ambientProgram, "useDepth")
            ambientGameLumaHandle = GLES20.glGetUniformLocation(ambientProgram, "gameLuma")
            ambientLookHandle = GLES20.glGetUniformLocation(ambientProgram, "look")
            ambientWorldHandle = GLES20.glGetUniformLocation(ambientProgram, "world")
            ambientTimeHandle = GLES20.glGetUniformLocation(ambientProgram, "time")
        }

        /** Gives both offscreen textures this size; false (and the blur off) when the GPU won't render into them. */
        private fun sizeTilt(width: Int, height: Int): Boolean {
            if (!tiltReady) return false
            if (width == tiltWidth && height == tiltHeight) return true
            var complete = true
            for (i in 0..1) {
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tiltTextures[i])
                GLES20.glTexImage2D(
                    GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
                )
                GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, tiltFbos[i])
                GLES20.glFramebufferTexture2D(
                    GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, tiltTextures[i], 0,
                )
                complete = complete && GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE
            }
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            if (!complete) {
                Log.e(TAG, "Offscreen ${width}x$height not renderable, tilt-shift off")
                tiltReady = false
                return false
            }
            tiltWidth = width
            tiltHeight = height
            return true
        }

        /** Gives the offscreen texture this size; false (and sharp scaling off) when the GPU won't render into it. */
        private fun sizePrescale(width: Int, height: Int): Boolean {
            if (width == prescaleWidth && height == prescaleHeight) return true
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, prescaleTexture)
            GLES20.glTexImage2D(
                GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0,
                GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
            )
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, prescaleFbo)
            GLES20.glFramebufferTexture2D(
                GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, prescaleTexture, 0,
            )
            val complete = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
            if (!complete) {
                Log.e(TAG, "Offscreen ${width}x$height not renderable, sharp scaling off")
                prescaleReady = false
                return false
            }
            prescaleWidth = width
            prescaleHeight = height
            return true
        }

        /** Moves from the shader running to the one asked for, keeping the running one when the new one cannot start. */
        private fun updateShader() {
            val wanted = pendingChoice
            if (wanted != activeChoice) {
                when (val route = ShaderRoute.pick(wanted, es3, chainCreated = false, error = null)) {
                    is ShaderRoute.Builtin -> {
                        destroyChain()
                        applyShader(route.preset)
                        if (pendingChoice == wanted) activeChoice = wanted
                        preparingPath = null
                    }
                    is ShaderRoute.KeepPrevious -> {
                        val library = wanted as ShaderChoice.Library
                        if (!es3) {
                            reportError(route.error ?: "Shader unavailable")
                            pendingChoice = activeChoice ?: ShaderChoice.OFF
                        } else if (preparingPath != library.path) {
                            preparingPath = library.path
                            val root = libraryRoot
                            val path = library.path
                            PREPARE_THREAD.execute {
                                val result = runCatching { SlangChain.prepare(root, path) }.fold(
                                    { plan -> if (plan == 0L) Prepared(path, 0L, SlangChain.lastError()) else Prepared(path, plan, null) },
                                    { e -> Prepared(path, 0L, e.message ?: e.javaClass.simpleName) },
                                )
                                // A result nobody picked up yet is replaced: free its plan.
                                prepared.getAndSet(result)?.let { if (it.plan != 0L) SlangChain.discard(it.plan) }
                                requestRender()
                            }
                        }
                    }
                    is ShaderRoute.Chain -> Unit
                }
            }
            val done = prepared.getAndSet(null) ?: return
            if (done.path != preparingPath) {
                // Prepared for a pick the player has since moved away from.
                if (done.plan != 0L) SlangChain.discard(done.plan)
                return
            }
            preparingPath = null
            if (done.plan != 0L) {
                finishChain(done.path, done.plan)
            } else if (pendingChoice == ShaderChoice.Library(done.path)) {
                reportError(done.error ?: "Shader unavailable")
                pendingChoice = activeChoice ?: ShaderChoice.OFF
            }
        }

        /** Frees a prepared plan nobody will use; the view is going away. */
        fun discardPrepared() {
            prepared.getAndSet(null)?.let { if (it.plan != 0L) SlangChain.discard(it.plan) }
        }

        /** A prepared plan arrived: build its GL objects, and switch to it only if it is still what the player wants. */
        private fun finishChain(path: String, plan: Long) {
            if (pendingChoice != ShaderChoice.Library(path)) {
                SlangChain.discard(plan)
                return
            }
            val handle = SlangChain.instantiate(plan)
            if (handle == 0L) {
                reportError(SlangChain.lastError())
                pendingChoice = activeChoice ?: ShaderChoice.OFF
                return
            }
            destroyChain()
            chain = handle
            chainFrame = 0
            chainSeq = -1L
            applyShader(ShaderPreset.OFF)   // the chain's picture is shown by the plain program, so colour, ambient and tilt-shift still apply
            activeChoice = ShaderChoice.Library(path)
        }

        private fun destroyChain() {
            if (chain != 0L) SlangChain.destroy(chain)
            chain = 0L
            chainActive = false
        }

        private fun reportError(message: String) {
            val first = message.lineSequence().firstOrNull { it.isNotBlank() } ?: message
            Log.e(TAG, "Library shader: $first")
            mainHandler.post { onShaderError?.invoke(first) }
        }

        /**
         * Draws the frame through the chain into [chainTexture], sized to the viewport; sets [chainActive]. Only for a new
         * frame or size: a redraw of the same one shows the last result, so history, feedback and FrameCount move once per
         * emulated frame (and a paused game costs no chain passes).
         */
        private fun runChain(videoWidth: Int, videoHeight: Int, size: ViewportSize, pictureSeq: Long) {
            chainActive = false
            if (chain == 0L || size.width <= 0 || size.height <= 0) return
            val resized = chainTexture == 0 || chainWidth != size.width || chainHeight != size.height
            if (!resized && chainSeq == pictureSeq) {
                chainActive = true
                return
            }
            if (resized) {
                // A new texture for a new size, not a re-specified one: some GPU drivers keep rendering into the old storage
                // of a texture whose size changes after it has been a framebuffer target.
                val ids = IntArray(1)
                if (chainTexture != 0) {
                    ids[0] = chainTexture
                    GLES20.glDeleteTextures(1, ids, 0)
                }
                GLES20.glGenTextures(1, ids, 0)
                chainTexture = ids[0]
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, chainTexture)
                GLES20.glTexImage2D(
                    GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, size.width, size.height, 0,
                    GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
                )
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
                GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture)
                chainWidth = size.width
                chainHeight = size.height
            }
            SlangChain.render(chain, texture, videoWidth, videoHeight, chainTexture, size.width, size.height, chainFrame++)
            chainSeq = pictureSeq
            chainActive = true
        }

        /** Compiles+links [preset]; on failure logs and keeps whatever program was already active. */
        private fun applyShader(preset: ShaderPreset) {
            if (preset.usesPipeline) {
                val replacement = runCatching { LibretroShaderRenderer(assets, preset) }.getOrElse {
                    Log.e(TAG, "Failed to build shader '${preset.id}', keeping previous", it)
                    pendingChoice = activeChoice ?: ShaderChoice.OFF
                    return
                }
                pipeline?.close()
                pipeline = replacement
                activeShader = preset
                return
            }
            val newProgram = runCatching { buildProgram(preset) }.getOrElse { error ->
                Log.e(TAG, "Failed to build shader '${preset.id}', keeping previous", error)
                null
            }
            if (newProgram == null) {
                pendingChoice = activeChoice ?: ShaderChoice.OFF
                return
            }

            if (program != 0) {
                GLES20.glDeleteProgram(program)
            }
            pipeline?.close()
            pipeline = null
            program = newProgram
            activeShader = preset
            positionHandle = GLES20.glGetAttribLocation(program, "position")

            GLES20.glUseProgram(program)
            GLES20.glUniform1i(GLES20.glGetUniformLocation(program, "tex"), 0)
            // Set per frame in onDrawFrame, since the video size depends on the loaded game.
            texSizeHandle = GLES20.glGetUniformLocation(program, "texSize")
            colorModeHandle = GLES20.glGetUniformLocation(program, "ccMode")
            ambientHandle = GLES20.glGetUniformLocation(program, "ccAmbient")
            viewHandle = GLES20.glGetUniformLocation(program, "ccView")
            lookHandle = GLES20.glGetUniformLocation(program, "ccLook")
            for ((name, value) in preset.uniforms) {
                val loc = GLES20.glGetUniformLocation(program, name)
                if (loc >= 0) {
                    GLES20.glUniform1f(loc, value)
                }
            }
        }

        private fun buildProgram(preset: ShaderPreset): Int = buildProgram(preset.vertexAsset, preset.fragmentAsset, preset.id)

        private fun buildProgram(vertexAsset: String, fragmentAsset: String, name: String): Int {
            val vertexSource = assets.open(vertexAsset).bufferedReader().use { it.readText() }
            val correction = assets.open("shaders/color_correction.glsl").bufferedReader().use { it.readText() }
            // Every fragment shader opens with this exact line; the correction goes right after it.
            val fragmentSource = assets.open(fragmentAsset).bufferedReader().use { it.readText() }
                .replaceFirst("precision mediump float;", "precision mediump float;\n$correction")

            val vertex = compileShader(GLES20.GL_VERTEX_SHADER, vertexSource)
            val fragment = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
            val program = GLES20.glCreateProgram()
            GLES20.glAttachShader(program, vertex)
            GLES20.glAttachShader(program, fragment)
            GLES20.glLinkProgram(program)

            val linked = IntArray(1)
            GLES20.glGetProgramiv(program, GLES20.GL_LINK_STATUS, linked, 0)
            GLES20.glDeleteShader(vertex)
            GLES20.glDeleteShader(fragment)
            if (linked[0] == 0) {
                val log = GLES20.glGetProgramInfoLog(program)
                GLES20.glDeleteProgram(program)
                error("Link failed for '$name': $log")
            }
            return program
        }

        private fun compileShader(type: Int, source: String): Int {
            val shader = GLES20.glCreateShader(type)
            GLES20.glShaderSource(shader, source)
            GLES20.glCompileShader(shader)
            val compiled = IntArray(1)
            GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, compiled, 0)
            if (compiled[0] == 0) {
                val log = GLES20.glGetShaderInfoLog(shader)
                GLES20.glDeleteShader(shader)
                error("Compile failed: $log")
            }
            return shader
        }
    }
}
