package com.khumam.gbaduo.controls

import android.view.KeyEvent.KEYCODE_BUTTON_L2
import android.view.KeyEvent.KEYCODE_BUTTON_R2
import android.view.KeyEvent.KEYCODE_DPAD_DOWN
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import org.junit.Assert.assertEquals
import org.junit.Test

class PadAxesTest {
    @Test fun hatPressesAndReleasesTheDpad() {
        val pad = PadAxes()
        assertEquals(listOf(KEYCODE_DPAD_UP to true, KEYCODE_DPAD_RIGHT to true), pad.update(PadAxes.Axes(hatX = 1f, hatY = -1f), useStick = true))
        assertEquals(emptyList<Pair<Int, Boolean>>(), pad.update(PadAxes.Axes(hatX = 1f, hatY = -1f), useStick = true))
        assertEquals(listOf(KEYCODE_DPAD_UP to false), pad.update(PadAxes.Axes(hatX = 1f), useStick = true))
        assertEquals(listOf(KEYCODE_DPAD_RIGHT to false), pad.update(PadAxes.Axes(), useStick = true))
    }

    @Test fun triggersAreL2AndR2WithSomeSlack() {
        val pad = PadAxes()
        assertEquals(emptyList<Pair<Int, Boolean>>(), pad.update(PadAxes.Axes(leftTrigger = 0.4f), useStick = true))
        assertEquals(listOf(KEYCODE_BUTTON_L2 to true), pad.update(PadAxes.Axes(leftTrigger = 0.6f), useStick = true))
        // Easing off a little doesn't let go.
        assertEquals(emptyList<Pair<Int, Boolean>>(), pad.update(PadAxes.Axes(leftTrigger = 0.4f), useStick = true))
        assertEquals(listOf(KEYCODE_BUTTON_L2 to false, KEYCODE_BUTTON_R2 to true), pad.update(PadAxes.Axes(rightTrigger = 1f), useStick = true))
    }

    @Test fun stickIsADpadOnlyWhenAsked() {
        val pad = PadAxes()
        assertEquals(emptyList<Pair<Int, Boolean>>(), pad.update(PadAxes.Axes(stickX = -1f, stickY = 1f), useStick = false))
        assertEquals(listOf(KEYCODE_DPAD_DOWN to true, KEYCODE_DPAD_LEFT to true), pad.update(PadAxes.Axes(stickX = -1f, stickY = 1f), useStick = true))
        assertEquals(emptyList<Pair<Int, Boolean>>(), pad.update(PadAxes.Axes(stickX = -0.4f, stickY = 0.4f), useStick = true))
        assertEquals(listOf(KEYCODE_DPAD_DOWN to false, KEYCODE_DPAD_LEFT to false), pad.update(PadAxes.Axes(stickX = -0.2f), useStick = true))
    }

    @Test fun realKeysTakeOverFromTheAxes() {
        val pad = PadAxes()
        pad.sawKey(KEYCODE_DPAD_UP)
        pad.sawKey(KEYCODE_BUTTON_L2)
        assertEquals(listOf(KEYCODE_BUTTON_R2 to true), pad.update(PadAxes.Axes(hatY = -1f, leftTrigger = 1f, rightTrigger = 1f), useStick = true))
    }
}
