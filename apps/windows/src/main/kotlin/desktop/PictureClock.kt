package desktop

import androidx.compose.runtime.BroadcastFrameClock
import javax.swing.Timer

/**
 * The clock for what moves over a game: it ticks with the game's pictures. On Compose's own clock one blinking dot has the
 * whole window drawn again all the time, 70 times a second over a game at 20 fps. Lossless Scaling takes every one of those
 * for a picture of the game. UI thread.
 */
class PictureClock {
    val frames = BroadcastFrameClock()
    private var last = 0L

    /** A new picture is about to be drawn. */
    fun tick() {
        last = System.nanoTime()
        if (frames.hasAwaiters) frames.sendFrame(last)
    }

    /** A paused game, or one that stands still, has no pictures to go with. */
    private val idle = Timer(IDLE_MS) { if (System.nanoTime() - last > IDLE_MS * 1_000_000L) tick() }
    fun start() = idle.start()
    fun stop() = idle.stop()

    private companion object { const val IDLE_MS = 100 }
}
