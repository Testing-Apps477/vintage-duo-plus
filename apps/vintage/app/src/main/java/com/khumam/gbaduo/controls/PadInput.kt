package com.khumam.gbaduo.controls

import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import kotlin.math.abs

/**
 * Controller input as the game and the mapping pages see it: key codes, with a [PadAxes] per controller turning its
 * hat, triggers and left stick into key presses. Main thread only.
 */
class PadInput {
    private val pads = mutableMapOf<Int, PadAxes>()

    /** A key event from a controller: its axes stop standing in for that key (see [PadAxes.sawKey]). */
    fun onKey(event: KeyEvent) {
        // Android's own d-pad keys made from an unhandled stick carry FLAG_FALLBACK: those aren't the pad's.
        if (event.flags and KeyEvent.FLAG_FALLBACK != 0) return
        if (!event.isFromSource(InputDevice.SOURCE_GAMEPAD) && !event.isFromSource(InputDevice.SOURCE_JOYSTICK)) return
        pads.getOrPut(event.deviceId) { PadAxes() }.sawKey(event.keyCode)
    }

    /** The key changes [event] makes, or null when it isn't a controller's axes. */
    fun onMotion(event: MotionEvent, useStick: Boolean): List<Pair<Int, Boolean>>? {
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK) || event.actionMasked != MotionEvent.ACTION_MOVE) return null
        fun axis(id: Int): Float {
            val value = event.getAxisValue(id)
            val flat = event.device?.getMotionRange(id, event.source)?.flat ?: 0f
            return if (abs(value) <= flat) 0f else value
        }
        val axes = PadAxes.Axes(
            hatX = axis(MotionEvent.AXIS_HAT_X),
            hatY = axis(MotionEvent.AXIS_HAT_Y),
            stickX = axis(MotionEvent.AXIS_X),
            stickY = axis(MotionEvent.AXIS_Y),
            leftTrigger = maxOf(axis(MotionEvent.AXIS_LTRIGGER), axis(MotionEvent.AXIS_BRAKE)),
            rightTrigger = maxOf(axis(MotionEvent.AXIS_RTRIGGER), axis(MotionEvent.AXIS_GAS)),
        )
        return pads.getOrPut(event.deviceId) { PadAxes() }.update(axes, useStick)
    }

    /** Forgets held axes (the game let go of every key: quick menu, focus lost). */
    fun releaseAll() = pads.values.forEach { it.releaseAll() }

    companion object {
        /** Codes past this are a button Android has no key code for: [UNKNOWN_BASE] + its scan code. */
        const val UNKNOWN_BASE = 0x10000

        /**
         * The code a key is mapped by. A controller Android has no layout for can send KEYCODE_UNKNOWN for every
         * button; those are told apart by scan code, so they can still be mapped.
         */
        fun codeOf(event: KeyEvent): Int =
            if (event.keyCode == KeyEvent.KEYCODE_UNKNOWN && event.scanCode != 0) UNKNOWN_BASE + event.scanCode else event.keyCode
    }
}
