package desktop

/** Waiting for a moment, to a fraction of a millisecond. One thread only. */
object Clock {
    private val exact = WholeScreen.ready && runCatching { keepPace(); true }.getOrDefault(false)

    /** pc.c: Windows neither slows this process down nor makes its timers coarser while another window covers it. */
    private external fun keepPace()
    /** pc.c: false when this Windows has no exact timer. */
    private external fun rest(nanos: Long): Boolean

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

/**
 * When to show each picture. Some frames take the emulator far longer than others (every fourth N64 frame is also saved
 * for rewind), so pictures shown as soon as they were done came unevenly. They all wait for the same point in their
 * frame's time instead: as late as the slowest of the last while needed, and no later. After a hitch the pictures that make
 * up for it keep 4/5 of a frame between them.
 */
class FramePacer {
    private var point = 0L
    private var last = 0L

    /** For the picture done at [ready] of the frame that was due to start at [due] and lasts [length]. */
    fun showAt(due: Long, ready: Long, length: Long): Long {
        point = maxOf(point - length / EASE_FRAMES, ready - due + MARGIN).coerceIn(0, length)
        last = maxOf(due + point, minOf(last + length * 4 / 5, ready + length), ready)
        return last
    }

    private companion object {
        /** The frames it takes to go from the end of a frame's time back to its start. */
        const val EASE_FRAMES = 600
        const val MARGIN = 500_000L
    }
}
