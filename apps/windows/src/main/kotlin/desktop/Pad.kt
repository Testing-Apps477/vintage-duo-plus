package desktop

/** An Xbox controller, or anything that plays one: Apollo and Steam present a tablet's or a PlayStation pad that way. */
object Pad {
    const val UP = 0x1
    const val DOWN = 0x2
    const val LEFT = 0x4
    const val RIGHT = 0x8
    const val START = 0x10
    const val BACK = 0x20
    const val LEFT_STICK = 0x40
    const val RIGHT_STICK = 0x80
    const val LEFT_BUTTON = 0x100
    const val RIGHT_BUTTON = 0x200
    const val A = 0x1000
    const val B = 0x2000
    const val X = 0x4000
    const val Y = 0x8000
    const val LEFT_TRIGGER = 1 shl 16
    const val RIGHT_TRIGGER = 1 shl 17

    private val NAMES = mapOf(
        UP to "D-pad up", DOWN to "D-pad down", LEFT to "D-pad left", RIGHT to "D-pad right", START to "Start", BACK to "Back",
        LEFT_STICK to "left stick click", RIGHT_STICK to "right stick click", LEFT_BUTTON to "LB", RIGHT_BUTTON to "RB",
        A to "A button", B to "B button", X to "X button", Y to "Y button", LEFT_TRIGGER to "LT", RIGHT_TRIGGER to "RT")

    fun name(button: Int): String = NAMES[button] ?: "button"

    /** The buttons held, and the sticks as x and y of the left one, then the right one (-1..1, y down). */
    class State(val pressed: Int, val sticks: FloatArray) {
        /** The D-pad as the left stick would press it. */
        val leftAsPad: Int get() {
            var out = 0
            if (sticks[0] < -0.5f) out = out or LEFT
            if (sticks[0] > 0.5f) out = out or RIGHT
            if (sticks[1] < -0.5f) out = out or UP
            if (sticks[1] > 0.5f) out = out or DOWN
            return out
        }
    }

    val NOTHING = State(0, FloatArray(4))

    private external fun read(slot: Int): Int

    /** The sticks of the last [read], 16 bits each: left x and y, right x and y (y up). */
    private external fun sticks(): Long

    /** Watches for a controller for as long as the program runs, and tells [onChange] what is pressed, on a thread of its own. */
    fun watch(onChange: (State) -> Unit) {
        // Only Windows has it.
        if (runCatching { System.loadLibrary("vdp_pad") }.isFailure) return
        Thread({
            var slot = -1
            var lastPressed = 0
            var lastSticks = 0L
            while (true) {
                var pressed = if (slot >= 0) read(slot) else -1
                var sticks = 0L
                if (pressed < 0) {
                    // Asking after a controller that isn't there is slow, so not often.
                    slot = (0..3).firstOrNull { read(it) >= 0 } ?: -1
                    pressed = 0
                } else sticks = sticks()
                if (pressed != lastPressed || sticks != lastSticks) {
                    lastPressed = pressed
                    lastSticks = sticks
                    onChange(State(pressed, axes(sticks)))
                }
                Thread.sleep(if (slot >= 0) 4 else 1000)
            }
        }, "controller").apply { isDaemon = true; start() }
    }

    private fun axes(packed: Long): FloatArray {
        val out = FloatArray(4) { (packed shr (it * 16)).toShort() / 32767f }
        for (i in 0..2 step 2) {
            val length = kotlin.math.hypot(out[i], out[i + 1])
            // Past the dead zone it starts from nothing, so a small push is a small push.
            val scale = if (length < DEAD_ZONE) 0f else (length - DEAD_ZONE) / (1 - DEAD_ZONE) / length
            out[i] = (out[i] * scale).coerceIn(-1f, 1f)
            out[i + 1] = (-out[i + 1] * scale).coerceIn(-1f, 1f)
        }
        return out
    }

    private const val DEAD_ZONE = 0.2f
}
