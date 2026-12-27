package desktop

/** Waiting for a moment, to a fraction of a millisecond. One thread only. */
object Clock {
    private val exact = WholeScreen.ready && runCatching { keepPace(); true }.getOrDefault(false)

    /** pc.c: Windows neither slows this process down nor makes its timers coarser while another window covers it. */
    private external fun keepPace()
    /** pc.c: false when this Windows has no exact timer. */
    private external fun rest(nanos: Long): Boolean

    /** pc.c: the screen's refreshes: the time one takes, and how long ago one started, both in ns; false when Windows can't say. */
    private external fun screen(answer: LongArray): Boolean
    private val answer = LongArray(2)

    /** The time one refresh of the screen takes, and a moment ([System.nanoTime]) one started; null when unknown. */
    fun refresh(): Refresh? {
        if (!exact || !runCatching { screen(answer) }.getOrDefault(false) || answer[0] !in 2_000_000L..40_000_000L) return null
        return Refresh(answer[0], System.nanoTime() - answer[1])
    }

    fun sleepUntil(time: Long) {
        while (true) {
            val left = time - System.nanoTime()
            if (left <= 0) return
            // Short of the time, then watching the clock: Java's own sleep is only good to a millisecond or two.
            if (exact && left > 1_500_000 && rest(left - 1_000_000)) continue
            if (left > 2_500_000) Thread.sleep((left - 2_000_000) / 1_000_000) else Thread.onSpinWait()
        }
    }
}

class Refresh(val length: Long, val started: Long)

/**
 * When to show each picture. Some frames take the emulator far longer than others (every fourth N64 frame is also saved
 * for rewind), so pictures shown as soon as they were done came unevenly. They all wait for the same point in their
 * frame's time instead: as late as the slowest of the last while needed, and no later. After a hitch the pictures that make
 * up for it keep nearly a frame between them.
 */
class FramePacer {
    private var point = 0L
    private var last = 0L

    /** For the picture done at [ready] of the frame that was due to start at [due] and lasts [length]. */
    fun showAt(due: Long, ready: Long, length: Long): Long {
        point = maxOf(point - length / EASE_FRAMES, ready - due + MARGIN).coerceIn(0, length)
        last = maxOf(due + point, minOf(last + shortest(length), ready + length), ready)
        return last
    }

    companion object {
        /** The least time from one picture to the next while making up for a hitch. */
        fun shortest(length: Long) = length * 15 / 16

        /** The frames it takes to go from the end of a frame's time back to its start. */
        private const val EASE_FRAMES = 600
        private const val MARGIN = 500_000L
    }
}

/**
 * Keeps the game in step with a screen of 60, 120, 180 or 240 Hz, as RetroArch does. A game at 60.0 fps on a screen at 59.95 drifts
 * past the moment the screen takes its next picture, and around that moment pictures are skipped and shown twice. So the
 * game goes at the screen's own pace (at most [MOST] faster or slower) and its pictures keep their distance from that moment.
 */
class ScreenStep(private val refresh: () -> Refresh? = Clock::refresh) {
    private var now: Refresh? = null
    /** From a picture being shown until the window starts to be drawn with it. */
    @Volatile private var delay = 1_000_000L

    /** The window's thread: it starts to draw a picture that was shown [nanos] ago. */
    fun drawn(nanos: Long) { delay += (nanos - delay).coerceIn(-DELAY_STEP, DELAY_STEP) }

    /** The time a frame of [length] gets on this screen: [length] itself when the two don't go together. */
    fun pace(length: Long): Long {
        now = refresh()?.takeIf { it.length >= SHORTEST }
        val screen = now ?: return length
        val fitted = Math.round(length.toDouble() / screen.length) * screen.length
        if (fitted > 0 && Math.abs(fitted - length) <= length * MOST) return fitted
        now = null
        return length
    }

    /** What to add to the next frame's start for pictures shown like the one at [shown] to be ready halfway between two refreshes. */
    fun correction(shown: Long): Long {
        val screen = now ?: return 0
        var off = Math.floorMod(shown + delay + DRAWING - screen.started - screen.length / 2, screen.length)
        if (off > screen.length / 2) off -= screen.length
        return (-off / 10).coerceIn(-STEP, STEP)
    }

    private companion object {
        const val MOST = 0.006
        /** On a faster screen the time to draw the window isn't known well enough to stay clear of the refreshes. */
        const val SHORTEST = 4_000_000L
        /** Roughly what the graphics card needs to draw the window. */
        const val DRAWING = 1_500_000L
        const val DELAY_STEP = 50_000L
        /** Too small to see. */
        const val STEP = 100_000L
    }
}

/**
 * A picture drawn by the GPU comes back one or more frames after the game drew it, and not always as many: shown as they
 * came, a game at 20 fps had its pictures up for two, three or four frames in turn. They all wait to be as late as the
 * latest of the last while instead.
 */
class PictureQueue<T : Any>(private val drop: (T) -> Unit) {
    private val waiting = ArrayDeque<Pair<T, Long>>()
    private var late = 0
    private var calm = 0

    /** [picture] was drawn [age] frames before frame [now]. */
    fun add(picture: T, now: Long, age: Int) {
        val its = age.coerceIn(0, MOST_LATE)
        if (its >= late) { late = its; calm = 0 }
        else if (++calm >= CALM_PICTURES) { late--; calm = 0 }
        waiting += picture to now - its
    }

    /** The picture to show in frame [now]; null to leave the last one up. [all]: the newest, however new. */
    fun next(now: Long, all: Boolean = false): T? {
        var found: T? = null
        while (waiting.isNotEmpty() && (all || waiting.first().second <= now - late)) {
            found?.let(drop)
            found = waiting.removeFirst().first
        }
        return found
    }

    private companion object {
        const val MOST_LATE = 3
        const val CALM_PICTURES = 600
    }
}
