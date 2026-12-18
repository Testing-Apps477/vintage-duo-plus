package com.khumam.gbaduo.controls

import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import org.junit.Assert.assertEquals
import org.junit.Test

class MenuStickTest {
    @Test fun halfTiltDoesNothing() {
        val s = MenuStick()
        assertEquals(0, s.update(0f, 0f, 0f, 0.55f))
        assertEquals(KEYCODE_DPAD_DOWN, s.update(0f, 0f, 0f, 0.7f))
    }

    @Test fun easingOffKeepsTheDirectionUntilNearTheMiddle() {
        val s = MenuStick()
        s.update(0f, 0f, 0f, -0.9f)
        assertEquals(KEYCODE_DPAD_UP, s.update(0f, 0f, 0f, -0.45f))
        assertEquals(0, s.update(0f, 0f, 0f, -0.3f))
    }

    @Test fun onlyTheStrongerAxisCounts() {
        val s = MenuStick()
        assertEquals(KEYCODE_DPAD_RIGHT, s.update(0f, 0f, 0.8f, 0.6f))
        // Rolling a little onto the other axis doesn't switch.
        assertEquals(KEYCODE_DPAD_RIGHT, s.update(0f, 0f, 0.55f, 0.6f))
        assertEquals(KEYCODE_DPAD_DOWN, s.update(0f, 0f, 0.2f, 0.8f))
    }

    @Test fun hatWinsOverTheStick() {
        val s = MenuStick()
        assertEquals(KEYCODE_DPAD_LEFT, s.update(-1f, 0f, 0f, 0.9f))
        assertEquals(KEYCODE_DPAD_DOWN, s.update(0f, 0f, 0f, 0.9f))
    }
}
