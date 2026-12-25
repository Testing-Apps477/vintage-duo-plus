package com.khumam.gbaduo.emu

import android.content.Context

/**
 * RetroArch-style rewind settings, app-wide in Settings > Saves: off by default. A game
 * reads them as it starts. Hardcore mode always keeps rewind off.
 *
 * @param bufferMb memory the history may use; more reaches further back.
 * @param granularity a point is recorded every this many frames; more reaches further back
 *   with the same memory, and each step back jumps further. Only for holding to rewind.
 * @param screen the rewind button opens the rewind screen (pictures of the last moments to pick from, see
 *   [RewindTimeline]); false: the game runs backwards while the button is held ([Rewinder]).
 */
data class RewindSettings(val enabled: Boolean, val bufferMb: Int, val granularity: Int, val screen: Boolean = true) {

    val bufferBytes: Long get() = bufferMb.toLong() * 1024 * 1024

    companion object {
        val BUFFER_SIZES = listOf(16, 32, 64, 128, 256)
        val GRANULARITIES = listOf(1, 2, 3, 4, 6, 10)
        val DEFAULT = RewindSettings(enabled = false, bufferMb = 64, granularity = 1)

        private const val PREFS = "player"
        private const val KEY_ON = "rewind"
        private const val KEY_BUFFER = "rewind_buffer_mb"
        private const val KEY_GRANULARITY = "rewind_granularity"
        private const val KEY_SCREEN = "rewind_screen"

        private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

        /** Values outside the offered choices (a hand-edited file) fall back to the defaults. */
        fun load(context: Context): RewindSettings {
            val p = prefs(context)
            return RewindSettings(
                enabled = p.getBoolean(KEY_ON, DEFAULT.enabled),
                bufferMb = p.getInt(KEY_BUFFER, DEFAULT.bufferMb).takeIf { it in BUFFER_SIZES } ?: DEFAULT.bufferMb,
                granularity = p.getInt(KEY_GRANULARITY, DEFAULT.granularity).takeIf { it in GRANULARITIES } ?: DEFAULT.granularity,
                screen = p.getBoolean(KEY_SCREEN, DEFAULT.screen),
            )
        }

        fun save(context: Context, settings: RewindSettings) {
            prefs(context).edit()
                .putBoolean(KEY_ON, settings.enabled)
                .putInt(KEY_BUFFER, settings.bufferMb)
                .putInt(KEY_GRANULARITY, settings.granularity)
                .putBoolean(KEY_SCREEN, settings.screen)
                .apply()
        }
    }
}

/** The native rewind history (plus/src/main/cpp/rewind_jni.c). Emu thread only, between frames, while a core is loaded. */
interface RewindBackend {
    /** Starts an empty history of at most [bytes]; false when the core or the memory isn't there. */
    fun start(bytes: Long): Boolean

    /** Records the core's state now. */
    fun push(): Boolean

    /** Loads the newest recorded point into the core and steps the history back: one of the [Rewinder] results. */
    fun pop(): Int

    fun stop()

    /** Records the core's state now and returns its number, or -1 when it couldn't (see [loadPoint]). */
    fun mark(): Long = -1

    /** The number of the oldest point still kept; past every number [mark] gave when there is none. */
    fun oldestPoint(): Long = Long.MAX_VALUE

    /** Loads the point [mark] gave the number of and forgets the ones after it; false when it is gone. */
    fun loadPoint(point: Long): Boolean = false

    /** DS: keeps the picture and input of the frame just played. */
    fun record() {}

    /** DS: shows the picture [frames] frames back without running the game: [Rewinder.STEPPED], or [Rewinder.OLDEST] at the end. */
    fun pictureBack(frames: Int): Int = Rewinder.EMPTY

    /** DS: rewind let go; with [apply] the game goes on from the picture on screen. */
    fun resume(apply: Boolean) {}
}

object RewindNative : RewindBackend {
    init {
        NativeLibs.load()
    }

    external override fun start(bytes: Long): Boolean
    external override fun stop()
    external fun clear()
    external override fun push(): Boolean
    external override fun pop(): Int
    external override fun mark(): Long
    external override fun oldestPoint(): Long
    external override fun loadPoint(point: Long): Boolean

    /** Memory the history holds now. */
    external fun bytes(): Long

    // The DS library only (nds/rewind_jni.c): the other consoles' libraries don't have these.
    external override fun record()
    external override fun pictureBack(frames: Int): Int
    external fun resumeAt(apply: Boolean): Boolean
    override fun resume(apply: Boolean) { resumeAt(apply) }
}

/**
 * Drives one game's rewind on the emu thread. While playing, [afterFrame] records a point
 * every [granularity] frames. While the rewind button is held, [stepBack] loads the
 * previous point each displayed frame (the caller then runs one frame to draw it, which
 * is not recorded). Reaching the oldest point keeps showing it. With [holdFrames] above 1, each point stays
 * on screen that many displayed frames ([HOLD] in between), so far-apart points rewind at a steady pace.
 *
 * With [pictures] (the DS, whose states are too big for one every frame) every played frame's picture is kept:
 * [stepBack] shows them backwards [pictureStep] frames at a time (the granularity the player chose, so it rewinds as
 * fast as the other consoles) without running the game, and [resume] then puts the game at the frame on screen.
 */
class Rewinder(
    private val backend: RewindBackend,
    private val granularity: Int,
    private val holdFrames: Int = 1,
    val pictures: Boolean = false,
    private val pictureStep: Int = 1,
) {
    private var rewound = false

    private var framesSincePoint = 0

    /** Displayed frames since the last point was loaded: the first step of a rewind loads at once. */
    private var held = Int.MAX_VALUE

    /** The newest point was recorded after the frame on screen now: it is the present, not the past. */
    private var newestIsNow = false

    /** After every frame the player played (not rewound ones). */
    fun afterFrame() {
        newestIsNow = false
        held = Int.MAX_VALUE
        if (pictures) backend.record()
        if (++framesSincePoint < granularity) return
        framesSincePoint = 0
        newestIsNow = backend.push()
    }

    /**
     * One step back: [EMPTY], [OLDEST], [STEPPED], or [HOLD] when the point on screen stays for this frame. The first step of a rewind passes over a point that is the
     * present: loading it and running the frame that draws it showed a frame ahead of the one on screen, so every
     * rewind used to start by jumping forward.
     */
    fun stepBack(): Int {
        if (pictures) {
            rewound = true
            return backend.pictureBack(pictureStep)
        }
        framesSincePoint = 0
        if (held < holdFrames - 1) {
            held++
            return HOLD
        }
        held = 0
        if (newestIsNow) {
            newestIsNow = false
            val present = backend.pop()
            if (present != STEPPED) return present
        }
        return backend.pop()
    }

    /** Rewind let go, before the next played frame. [apply] false when a state was loaded instead. */
    fun resume(apply: Boolean = true) {
        if (!rewound) return
        rewound = false
        framesSincePoint = 0
        backend.resume(apply)
    }

    fun stop() = backend.stop()

    companion object {
        const val EMPTY = 0
        const val OLDEST = 1
        const val STEPPED = 2
        const val HOLD = 3

        /** Null when rewind is off, the game runs in hardcore mode, or the history could not be made. */
        fun start(
            settings: RewindSettings?,
            hardcore: Boolean,
            backend: RewindBackend = RewindNative,
            holdFrames: Int = 1,
            pictures: Boolean = false,
            pictureStep: Int = 1,
        ): Rewinder? {
            if (settings == null || !settings.enabled || settings.screen || hardcore) return null
            if (!backend.start(settings.bufferBytes)) return null
            return Rewinder(backend, settings.granularity.coerceAtLeast(1), holdFrames.coerceAtLeast(1), pictures, pictureStep.coerceAtLeast(1))
        }
    }
}
