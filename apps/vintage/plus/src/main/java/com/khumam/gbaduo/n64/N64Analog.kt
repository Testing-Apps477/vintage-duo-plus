package com.khumam.gbaduo.n64

import android.view.InputDevice
import android.view.MotionEvent
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.NativeCore
import com.khumam.gbaduo.emu.NativeLibs
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The N64's analog stick (and the C buttons as a second stick) and the PSP's, from a controller's sticks and the touch stick
 * together: whichever is pushed further wins. Main thread; the core reads the result at its next frame
 * (NativeCore.setAnalog).
 */
object N64Analog {
    const val CONTROL = 0
    const val C_BUTTONS = 1

    private val pad = Array(2) { FloatArray(2) }
    private val touch = Array(2) { FloatArray(2) }

    /** A controller's stick movement; true when it was one (only while an N64 or PSP game runs). */
    fun onMotion(event: MotionEvent): Boolean {
        if (!running) return false
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK) || event.actionMasked != MotionEvent.ACTION_MOVE) return false
        fun axis(id: Int): Float {
            val value = event.getAxisValue(id)
            val flat = event.device?.getMotionRange(id, event.source)?.flat ?: 0f
            return if (abs(value) <= flat) 0f else value
        }
        setPad(CONTROL, axis(MotionEvent.AXIS_X), axis(MotionEvent.AXIS_Y))
        if (NativeLibs.loaded == Console.N64) setPad(C_BUTTONS, axis(MotionEvent.AXIS_Z), axis(MotionEvent.AXIS_RZ))
        return true
    }

    fun setPad(stick: Int, x: Float, y: Float) {
        pad[stick][0] = x; pad[stick][1] = y
        publish(stick)
    }

    /** The touch stick at [x], [y] (-1..1, y down); 0, 0 when let go. */
    fun setTouch(stick: Int, x: Float, y: Float) {
        touch[stick][0] = x; touch[stick][1] = y
        publish(stick)
    }

    /** Lets go of everything (the game lost focus, the quick menu opened). */
    fun releaseAll() {
        for (stick in 0..1) {
            pad[stick].fill(0f); touch[stick].fill(0f)
            publish(stick)
        }
    }

    /**
     * True once the N64's or PSP's library is the one loaded. Not [Console.current]: before a game starts that is the console
     * played last, and calling into NativeCore then would load that library for another console's game, which
     * makes the player start over in a new process, again and again.
     */
    private val running: Boolean get() = NativeLibs.loaded?.hasStick == true

    private fun publish(stick: Int) {
        if (!running) return
        val p = pad[stick]
        val t = touch[stick]
        val use = if (hypot(t[0], t[1]) > hypot(p[0], p[1])) t else p
        NativeCore.setAnalog(stick, use[0], use[1])
    }
}
