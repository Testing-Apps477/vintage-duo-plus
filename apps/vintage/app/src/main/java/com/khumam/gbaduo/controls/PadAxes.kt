package com.khumam.gbaduo.controls

import android.view.KeyEvent
import kotlin.math.abs

/**
 * A controller's axes as key presses, for pads that send some buttons only as axes. An Xbox controller's d-pad is a
 * hat (HAT_X/HAT_Y) and its triggers are LTRIGGER/RTRIGGER (or BRAKE/GAS): no key events at all, so without this the
 * d-pad, L2 and R2 never reached the game. The left stick works as a d-pad too, for games with no analog stick.
 *
 * Pure: feed it axis values, get back the key codes that went down or up. One per controller. A pad that also sends
 * real d-pad or trigger keys is told so with [sawKey], and from then on those axes are left to the keys, so a press
 * never counts twice.
 */
class PadAxes {

    /** Key codes this instance holds down now. */
    private val held = mutableSetOf<Int>()
    private var realDpad = false
    private var realL2 = false
    private var realR2 = false

    data class Axes(
        val hatX: Float = 0f,
        val hatY: Float = 0f,
        val stickX: Float = 0f,
        val stickY: Float = 0f,
        val leftTrigger: Float = 0f,
        val rightTrigger: Float = 0f,
    )

    /** A real key event from this controller: its axes stop standing in for that key. */
    fun sawKey(keyCode: Int) {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> realDpad = true
            KeyEvent.KEYCODE_BUTTON_L2 -> realL2 = true
            KeyEvent.KEYCODE_BUTTON_R2 -> realR2 = true
        }
    }

    /**
     * The new axis values; returns the changes as (key code, down) in a fixed order, ups first.
     * [useStick] false leaves the left stick alone (the N64's stick is analog).
     */
    fun update(axes: Axes, useStick: Boolean): List<Pair<Int, Boolean>> {
        val want = mutableSetOf<Int>()
        if (!realDpad) {
            direction(axes.hatX, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, HAT, HAT, want)
            direction(axes.hatY, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, HAT, HAT, want)
            if (useStick) {
                direction(axes.stickX, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, STICK_PRESS, STICK_RELEASE, want)
                direction(axes.stickY, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, STICK_PRESS, STICK_RELEASE, want)
            }
        }
        if (!realL2) trigger(axes.leftTrigger, KeyEvent.KEYCODE_BUTTON_L2, want)
        if (!realR2) trigger(axes.rightTrigger, KeyEvent.KEYCODE_BUTTON_R2, want)

        val changes = mutableListOf<Pair<Int, Boolean>>()
        for (key in ORDER) if (key in held && key !in want) changes += key to false
        for (key in ORDER) if (key in want && key !in held) changes += key to true
        held.clear()
        held += want
        return changes
    }

    /** Forgets what is held without reporting it (the game already let go of everything). */
    fun releaseAll() = held.clear()

    /** Past [press] it goes down; once down it stays until back under [release], so a stick near the edge doesn't chatter. */
    private fun direction(value: Float, negative: Int, positive: Int, press: Float, release: Float, want: MutableSet<Int>) {
        if (value <= -(if (negative in held) release else press)) want += negative
        if (value >= (if (positive in held) release else press)) want += positive
    }

    private fun trigger(value: Float, key: Int, want: MutableSet<Int>) {
        if (abs(value) >= (if (key in held) TRIGGER_RELEASE else TRIGGER_PRESS)) want += key
    }

    companion object {
        const val HAT = 0.5f
        const val STICK_PRESS = 0.5f
        const val STICK_RELEASE = 0.35f
        const val TRIGGER_PRESS = 0.5f
        const val TRIGGER_RELEASE = 0.3f

        private val ORDER = listOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_BUTTON_L2, KeyEvent.KEYCODE_BUTTON_R2,
        )
    }
}
