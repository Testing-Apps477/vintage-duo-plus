package com.khumam.gbaduo.controls

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * Controller stick and hat navigation for menus, in place of Android's own. Android turns a stick into d-pad
 * presses at half tilt and repeats them every 50 ms while held, so the cursor races past rows; here the stick needs
 * a firmer push ([MenuStick]) and a held direction repeats at a readable pace. The d-pad keys are sent through
 * [send] (an activity's or dialog's dispatchKeyEvent); when nothing takes one, focus moves the way Android would.
 * Main thread only.
 */
class MenuStickNav(private val send: (KeyEvent) -> Boolean, private val root: () -> View?) {
    private val stick = MenuStick()
    private val handler = Handler(Looper.getMainLooper())
    private var key = 0
    private var deviceId = 0
    private var downTime = 0L
    private var repeats = 0

    private val repeat = object : Runnable {
        override fun run() {
            if (key == 0) return
            press(key, ++repeats)
            handler.postDelayed(this, MenuStick.REPEAT_EVERY_MS)
        }
    }

    /** True when [event] was a controller's axes (taken here, even with nothing to do); false to leave it alone. */
    fun onMotion(event: MotionEvent): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK)) return false
        if (event.actionMasked != MotionEvent.ACTION_MOVE) return true
        fun axis(id: Int): Float {
            val value = event.getAxisValue(id)
            val flat = event.device?.getMotionRange(id, event.source)?.flat ?: 0f
            return if (abs(value) <= flat) 0f else value
        }
        deviceId = event.deviceId
        val next = stick.update(axis(MotionEvent.AXIS_HAT_X), axis(MotionEvent.AXIS_HAT_Y), axis(MotionEvent.AXIS_X), axis(MotionEvent.AXIS_Y))
        if (next == key) return true
        handler.removeCallbacks(repeat)
        if (key != 0) send(keyEvent(key, KeyEvent.ACTION_UP, 0))
        key = next
        if (next != 0) {
            downTime = SystemClock.uptimeMillis()
            repeats = 0
            press(next, 0)
            handler.postDelayed(repeat, MenuStick.REPEAT_START_MS)
        }
        return true
    }

    /** Lets go without sending anything (the menu closed or lost focus). */
    fun stop() {
        handler.removeCallbacks(repeat)
        key = 0
        stick.reset()
    }

    private fun keyEvent(code: Int, action: Int, repeat: Int): KeyEvent {
        val now = SystemClock.uptimeMillis()
        return KeyEvent(downTime, now, action, code, repeat, 0, deviceId, 0, 0, InputDevice.SOURCE_GAMEPAD)
    }

    private fun press(code: Int, repeat: Int) {
        if (!send(keyEvent(code, KeyEvent.ACTION_DOWN, repeat))) moveFocus(code)
    }

    /** What Android does with a d-pad press nothing handled: the first one from touch just shows the focus. */
    private fun moveFocus(code: Int) {
        val root = root() ?: return
        val focused = root.findFocus()
        if (root.isInTouchMode || focused == null) {
            val target = focused ?: ArrayList<View>().also { root.addFocusables(it, View.FOCUS_DOWN, View.FOCUSABLES_ALL) }.firstOrNull()
            target?.requestFocusFromTouch()
            return
        }
        val direction = when (code) {
            KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
            else -> View.FOCUS_RIGHT
        }
        focused.focusSearch(direction)?.requestFocus(direction)
    }
}
