package desktop

import com.khumam.gbaduo.emu.GbaKeys

/** An Xbox controller, or anything that plays one: Apollo and Steam present a tablet's or a PlayStation pad that way. */
object Pad {
    const val UP = 0x1
    const val DOWN = 0x2
    const val START = 0x10
    const val RIGHT_STICK = 0x80
    const val A = 0x1000
    const val B = 0x2000
    const val LEFT_TRIGGER = 1 shl 16
    const val RIGHT_TRIGGER = 1 shl 17

    /** The phone app's usual layout. */
    private val GAME = mapOf(
        UP to GbaKeys.UP, DOWN to GbaKeys.DOWN, 0x4 to GbaKeys.LEFT, 0x8 to GbaKeys.RIGHT,
        START to GbaKeys.START, 0x20 to GbaKeys.SELECT, 0x100 to GbaKeys.L, 0x200 to GbaKeys.R,
        A to GbaKeys.A, B to GbaKeys.B, 0x4000 to GbaKeys.X, 0x8000 to GbaKeys.Y,
    )

    fun gameKeys(pressed: Int): Int = GAME.entries.fold(0) { keys, (button, key) -> if (pressed and button != 0) keys or key else keys }

    private external fun read(slot: Int): Int

    /** Watches for a controller for as long as the program runs, and tells [onChange] what is pressed, on a thread of its own. */
    fun watch(onChange: (Int) -> Unit) {
        // Only Windows has it.
        if (runCatching { System.loadLibrary("vdp_pad") }.isFailure) return
        Thread({
            var slot = -1
            var last = 0
            while (true) {
                var pressed = if (slot >= 0) read(slot) else -1
                if (pressed < 0) {
                    // Asking after a controller that isn't there is slow, so not often.
                    slot = (0..3).firstOrNull { read(it) >= 0 } ?: -1
                    pressed = 0
                }
                if (pressed != last) { last = pressed; onChange(pressed) }
                Thread.sleep(if (slot >= 0) 4 else 1000)
            }
        }, "controller").apply { isDaemon = true; start() }
    }
}
