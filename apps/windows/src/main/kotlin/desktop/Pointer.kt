package desktop

import java.awt.MouseInfo
import java.awt.Robot
import java.awt.event.InputEvent
import javax.swing.Timer
import kotlin.math.abs
import kotlin.math.roundToInt

/** The mouse, moved and clicked with a controller: for what is only made for touch. */
class Pointer {
    private val robot = Robot()
    private var x = 0f
    private var y = 0f
    private var state = Pad.NOTHING
    private var down = false
    private var scrolled = 0f
    private val timer = Timer(8) { step() }.apply { start() }

    init { MouseInfo.getPointerInfo().location.let { x = it.x.toFloat(); y = it.y.toFloat() } }

    /** False when the player is done with it. */
    fun onPad(now: Pad.State, new: Int): Boolean {
        state = now
        press(now.pressed and Pad.A != 0)
        return new and (Pad.B or Pad.START) == 0
    }

    private fun press(on: Boolean) {
        if (on == down) return
        down = on
        if (on) robot.mousePress(InputEvent.BUTTON1_DOWN_MASK) else robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK)
    }

    private fun step() {
        fun held(bit: Int) = if (state.pressed and bit != 0) 0.35f else 0f
        // Slow near the middle, for small things.
        fun speed(push: Float) = push * (0.25f + 0.75f * abs(push)) * 9f
        val dx = speed((state.sticks[0] + held(Pad.RIGHT) - held(Pad.LEFT)).coerceIn(-1f, 1f))
        val dy = speed((state.sticks[1] + held(Pad.DOWN) - held(Pad.UP)).coerceIn(-1f, 1f))
        if (dx != 0f || dy != 0f) {
            robot.mouseMove((x + dx).roundToInt(), (y + dy).roundToInt())
            x += dx
            y += dy
            // Stopped at the screen's edge.
            val at = MouseInfo.getPointerInfo().location
            if (abs(at.x - x) > 20) x = at.x.toFloat()
            if (abs(at.y - y) > 20) y = at.y.toFloat()
        }
        scrolled += state.sticks[3] * 0.12f
        val notches = scrolled.toInt()
        if (notches != 0) { robot.mouseWheel(notches); scrolled -= notches }
    }

    fun end() { timer.stop(); press(false) }
}
