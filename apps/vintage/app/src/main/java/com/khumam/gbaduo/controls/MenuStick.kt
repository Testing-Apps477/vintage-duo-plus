package com.khumam.gbaduo.controls

import android.view.KeyEvent
import kotlin.math.abs

/**
 * Which way a controller points for menu navigation: one direction at a time, from the hat (d-pad) or else the left
 * stick. The stick has to be pushed well past the middle to move ([PRESS]) and only lets go once it is back near
 * the middle ([RELEASE]), and only its stronger axis counts, so a stick resting off-centre or pushed a little
 * diagonally doesn't jump the cursor. Pure: one per controller, fed axis values, gives back a d-pad key code or 0.
 */
class MenuStick {
    var held = 0
        private set

    fun update(hatX: Float, hatY: Float, stickX: Float, stickY: Float): Int {
        held = pick(hatX, hatY, HAT, HAT) ?: pick(stickX, stickY, PRESS, RELEASE) ?: 0
        return held
    }

    fun reset() { held = 0 }

    private fun pick(x: Float, y: Float, press: Float, release: Float): Int? {
        val strongest = if (abs(x) > abs(y)) (if (x < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
        else (if (y < 0) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_DOWN)
        val big = maxOf(abs(x), abs(y))
        if (strongest == held && big >= release) return held
        if (big >= press) return strongest
        // A little drift onto the other axis doesn't drop a held direction.
        if (held != 0 && along(held, x, y) >= release) return held
        return null
    }

    private fun along(key: Int, x: Float, y: Float) = when (key) {
        KeyEvent.KEYCODE_DPAD_LEFT -> -x
        KeyEvent.KEYCODE_DPAD_RIGHT -> x
        KeyEvent.KEYCODE_DPAD_UP -> -y
        KeyEvent.KEYCODE_DPAD_DOWN -> y
        else -> 0f
    }

    companion object {
        const val HAT = 0.5f
        const val PRESS = 0.65f
        const val RELEASE = 0.4f
        /** A held direction moves once, waits this long, then repeats every [REPEAT_EVERY_MS]. */
        const val REPEAT_START_MS = 400L
        const val REPEAT_EVERY_MS = 150L
    }
}
