package com.khumam.gbaduo.emu

import android.view.KeyEvent

import android.view.KeyEvent.KEYCODE_BUTTON_A
import android.view.KeyEvent.KEYCODE_BUTTON_B
import android.view.KeyEvent.KEYCODE_BUTTON_L1
import android.view.KeyEvent.KEYCODE_BUTTON_L2
import android.view.KeyEvent.KEYCODE_BUTTON_R1
import android.view.KeyEvent.KEYCODE_BUTTON_R2
import android.view.KeyEvent.KEYCODE_BUTTON_SELECT
import android.view.KeyEvent.KEYCODE_BUTTON_START
import android.view.KeyEvent.KEYCODE_BUTTON_X
import android.view.KeyEvent.KEYCODE_DPAD_LEFT
import android.view.KeyEvent.KEYCODE_DPAD_RIGHT
import android.view.KeyEvent.KEYCODE_DPAD_UP
import android.view.KeyEvent.KEYCODE_VOLUME_UP
import com.khumam.gbaduo.controls.Binding
import com.khumam.gbaduo.controls.Change
import com.khumam.gbaduo.controls.ControlScheme
import com.khumam.gbaduo.controls.FastForwardMode
import com.khumam.gbaduo.controls.HotkeyAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class InputMapperTest {
    @Test fun aButtonOnSeveralKeysIsHeldUntilTheLastIsReleased() {
        val scheme = (ControlScheme.DEFAULT.addButton(GbaKeys.L, KEYCODE_BUTTON_R2) as Change.Done).scheme
        val mapper = InputMapper(scheme)
        mapper.onKey(KEYCODE_BUTTON_R2, true)
        assertEquals(GbaKeys.L, mapper.keys())
        mapper.onKey(KEYCODE_BUTTON_L1, true)
        mapper.onKey(KEYCODE_BUTTON_R2, false)
        assertEquals(GbaKeys.L, mapper.keys())
        mapper.onKey(KEYCODE_BUTTON_L1, false)
        assertEquals(0, mapper.keys())
        // Letting go of everything forgets the keys too.
        mapper.onKey(KEYCODE_BUTTON_L1, true)
        mapper.releaseAll()
        mapper.onKey(KEYCODE_BUTTON_R2, true)
        mapper.onKey(KEYCODE_BUTTON_R2, false)
        assertEquals(0, mapper.keys())
    }

    @Test fun rewindLastsWhileItsButtonIsHeld() {
        val scheme = (ControlScheme.DEFAULT.assignAction(HotkeyAction.REWIND, Binding.Single(KEYCODE_BUTTON_X)) as Change.Done).scheme
        var now = 0L
        val mapper = InputMapper(scheme) { now }
        assertEquals(KeyResult.Action(HotkeyAction.REWIND), mapper.onKey(KEYCODE_BUTTON_X, true))
        assertTrue(mapper.rewind())
        assertEquals(KeyResult.Consumed, mapper.onKey(KEYCODE_BUTTON_X, true, repeatCount = 1))
        assertTrue(mapper.rewind())
        assertEquals(KeyResult.Consumed, mapper.onKey(KEYCODE_BUTTON_X, false))
        now += AFTER_GRACE
        assertFalse(mapper.rewind())
        mapper.onKey(KEYCODE_BUTTON_X, true)
        mapper.releaseAll()
        assertFalse(mapper.rewind())
    }

    @Test fun rewindRidesOverATriggersChatter() {
        val scheme = (ControlScheme.DEFAULT.assignAction(HotkeyAction.REWIND, Binding.Single(KEYCODE_BUTTON_L2)) as Change.Done).scheme
        var now = 0L
        val mapper = InputMapper(scheme) { now }
        mapper.onKey(KEYCODE_BUTTON_L2, true)
        // An analog trigger held near its threshold: up and down again a few milliseconds apart.
        repeat(5) {
            now += 8_000_000L
            mapper.onKey(KEYCODE_BUTTON_L2, false)
            assertTrue(mapper.rewind())
            now += 8_000_000L
            assertTrue(mapper.rewind())
            mapper.onKey(KEYCODE_BUTTON_L2, true)
            assertTrue(mapper.rewind())
        }
        // Really let go: rewind ends a moment later.
        mapper.onKey(KEYCODE_BUTTON_L2, false)
        now += 50_000_000L
        assertTrue(mapper.rewind())
        now += 60_000_000L
        assertFalse(mapper.rewind())
        assertEquals(0, mapper.keys())
    }

    @Test fun rewindComboKeepsGoingUntilItsButtonIsReleased() {
        var scheme = (ControlScheme.DEFAULT.setHotkeyButton(KEYCODE_BUTTON_SELECT) as Change.Done).scheme
        scheme = (scheme.assignAction(HotkeyAction.REWIND, Binding.WithHotkey(KEYCODE_BUTTON_L1)) as Change.Done).scheme
        var now = 0L
        val mapper = InputMapper(scheme) { now }
        mapper.onKey(KEYCODE_BUTTON_SELECT, true)
        assertEquals(KeyResult.Action(HotkeyAction.REWIND), mapper.onKey(KEYCODE_BUTTON_L1, true))
        assertTrue(mapper.rewind())
        mapper.onKey(KEYCODE_BUTTON_SELECT, false)
        assertTrue(mapper.rewind())
        assertEquals(0, mapper.keys() and GbaKeys.L) // L stays away from the game
        mapper.onKey(KEYCODE_BUTTON_L1, false)
        now += AFTER_GRACE
        assertFalse(mapper.rewind())
        // L alone is still the game's L.
        mapper.onKey(KEYCODE_BUTTON_L1, true)
        assertFalse(mapper.rewind())
        assertEquals(GbaKeys.L, mapper.keys())
    }

    @Test fun touchFastForwardAndPhysicalR2ReleaseIndependently() {
        val mapper = InputMapper()
        mapper.setTouchFastForward(true)
        mapper.onKey(KeyEvent.KEYCODE_BUTTON_R2, true)
        mapper.setTouchFastForward(false)
        assertTrue(mapper.fastForward())
        mapper.onKey(KeyEvent.KEYCODE_BUTTON_R2, false)
        assertFalse(mapper.fastForward())
        mapper.setTouchFastForward(true); mapper.releaseAll(); assertFalse(mapper.fastForward())
    }

    @Test fun touchAndGamepadReleaseIndependently() {
        val mapper = InputMapper()
        mapper.onKey(KeyEvent.KEYCODE_DPAD_LEFT, true)
        mapper.touchKeys = GbaKeys.LEFT or GbaKeys.A
        mapper.touchKeys = 0
        assertEquals(GbaKeys.LEFT, mapper.keys())
        mapper.touchKeys = GbaKeys.A
        mapper.onKey(KeyEvent.KEYCODE_DPAD_LEFT, false)
        assertEquals(GbaKeys.A, mapper.keys())
        mapper.releaseAll()
        assertEquals(0, mapper.keys())
    }

    @Test fun labelledTouchButtonsIgnoreControllerRemappingAndRejectExtraBits() {
        val remapped = ControlScheme.DEFAULT.copy(buttons = ControlScheme.DEFAULT.buttons + mapOf(
            GbaKeys.A to KEYCODE_BUTTON_B,
            GbaKeys.B to KEYCODE_BUTTON_A,
        ))
        val mapper = InputMapper(remapped)
        mapper.touchKeys = GbaKeys.A or (1 shl 15)
        assertEquals(GbaKeys.A, mapper.keys())
        mapper.touchKeys = 0
        mapper.onKey(KEYCODE_BUTTON_A, down = true)
        assertEquals(GbaKeys.B, mapper.keys())
        mapper.onKey(KEYCODE_BUTTON_A, down = false)
        assertEquals(0, mapper.keys())
    }

    private fun scheme(block: (ControlScheme) -> ControlScheme): ControlScheme = block(ControlScheme.DEFAULT)

    private fun ControlScheme.done(change: Change): ControlScheme = (change as Change.Done).scheme

    private fun withHotkey(fast: Binding? = null): ControlScheme {
        var s = ControlScheme.DEFAULT
        s = s.done(s.setHotkeyButton(KEYCODE_BUTTON_SELECT))
        s = s.done(s.assignAction(HotkeyAction.QUICK_SAVE, Binding.WithHotkey(KEYCODE_BUTTON_R1)))
        if (fast != null) s = s.done(s.assignAction(HotkeyAction.FAST_FORWARD, fast))
        return s
    }

    @Test
    fun defaultFaceButtonsFollowLabels() {
        val mapper = InputMapper()
        mapper.onKey(KEYCODE_BUTTON_A, down = true)
        assertEquals(GbaKeys.A, mapper.keys())
        mapper.onKey(KEYCODE_BUTTON_A, down = false)
        mapper.onKey(KEYCODE_BUTTON_B, down = true)
        assertEquals(GbaKeys.B, mapper.keys())
    }

    @Test
    fun remappedKeyDrivesItsButton() {
        val s = ControlScheme.DEFAULT.let { it.done(it.assignButton(GbaKeys.A, KEYCODE_BUTTON_X)) }
        val mapper = InputMapper(s)
        mapper.onKey(KEYCODE_BUTTON_X, down = true)
        assertEquals(GbaKeys.A, mapper.keys())
        assertEquals(KeyResult.Consumed, mapper.onKey(KEYCODE_BUTTON_X, down = false))
        // BUTTON_A was swapped onto the button X used to be... X was free, so A is unused now.
        assertEquals(KeyResult.Ignored, mapper.onKey(KEYCODE_BUTTON_A, down = true))
    }

    @Test
    fun mapsShouldersStartSelectAndDpad() {
        val mapper = InputMapper()
        mapper.onKey(KEYCODE_BUTTON_L1, down = true)
        mapper.onKey(KEYCODE_BUTTON_R1, down = true)
        mapper.onKey(KEYCODE_BUTTON_START, down = true)
        mapper.onKey(KEYCODE_BUTTON_SELECT, down = true)
        mapper.onKey(KEYCODE_DPAD_UP, down = true)
        assertEquals(GbaKeys.L or GbaKeys.R or GbaKeys.START or GbaKeys.SELECT or GbaKeys.UP, mapper.keys())
    }

    @Test
    fun releasingAKeyClearsItsBit() {
        val mapper = InputMapper()
        mapper.onKey(KEYCODE_DPAD_LEFT, down = true)
        mapper.onKey(KEYCODE_DPAD_LEFT, down = false)
        assertEquals(0, mapper.keys())
    }

    @Test
    fun unmappedKeyIsIgnored() {
        val mapper = InputMapper()
        assertEquals(KeyResult.Ignored, mapper.onKey(KEYCODE_VOLUME_UP, down = true))
        assertEquals(0, mapper.keys())
    }

    @Test
    fun singleActionReturnsAction() {
        val mapper = InputMapper()
        assertEquals(KeyResult.Action(HotkeyAction.QUICK_MENU), mapper.onKey(KEYCODE_BUTTON_L2, down = true))
        assertEquals(KeyResult.Consumed, mapper.onKey(KEYCODE_BUTTON_L2, down = false))
    }

    @Test
    fun holdFastForward() {
        val mapper = InputMapper()
        assertEquals(false, mapper.fastForward())
        mapper.onKey(KEYCODE_BUTTON_R2, down = true)
        assertEquals(true, mapper.fastForward())
        mapper.onKey(KEYCODE_BUTTON_R2, down = false)
        assertEquals(false, mapper.fastForward())
    }

    @Test
    fun toggleFastForward() {
        val mapper = InputMapper(ControlScheme.DEFAULT.withFfMode(FastForwardMode.TOGGLE))
        mapper.onKey(KEYCODE_BUTTON_R2, down = true)
        mapper.onKey(KEYCODE_BUTTON_R2, down = false)
        assertEquals(true, mapper.fastForward())
        mapper.onKey(KEYCODE_BUTTON_R2, down = true)
        mapper.onKey(KEYCODE_BUTTON_R2, down = false)
        assertEquals(false, mapper.fastForward())
    }

    @Test
    fun hotkeyComboFiresAndBlocksGame() {
        val mapper = InputMapper(withHotkey())
        assertEquals(KeyResult.Consumed, mapper.onKey(KEYCODE_BUTTON_SELECT, down = true))
        assertEquals(0, mapper.keys())
        assertEquals(KeyResult.Action(HotkeyAction.QUICK_SAVE), mapper.onKey(KEYCODE_BUTTON_R1, down = true))
        assertEquals(0, mapper.keys())
        mapper.onKey(KEYCODE_BUTTON_R1, down = false)
        mapper.onKey(KEYCODE_BUTTON_SELECT, down = false)
        repeat(4) { assertEquals(0, mapper.keys()) }
    }

    @Test
    fun hotkeyOnlyActionOnGameButtonFiresOnlyWithHotkey() {
        var s = ControlScheme.DEFAULT
        s = s.done(s.setHotkeyButton(KEYCODE_BUTTON_X))
        s = s.done(s.assignAction(HotkeyAction.QUICK_SAVE, Binding.Single(KEYCODE_BUTTON_A)))
        s = s.done(s.assignAction(HotkeyAction.EXIT, Binding.Single(KEYCODE_BUTTON_START)))
        val mapper = InputMapper(s)

        assertEquals(KeyResult.Consumed, mapper.onKey(KEYCODE_BUTTON_A, down = true))
        assertEquals(GbaKeys.A, mapper.keys())
        mapper.onKey(KEYCODE_BUTTON_A, down = false)
        assertEquals(0, mapper.keys())

        mapper.onKey(KEYCODE_BUTTON_X, down = true)
        assertEquals(KeyResult.Action(HotkeyAction.QUICK_SAVE), mapper.onKey(KEYCODE_BUTTON_A, down = true))
        assertEquals(0, mapper.keys())
        mapper.onKey(KEYCODE_BUTTON_A, down = false)
        assertEquals(KeyResult.Action(HotkeyAction.EXIT), mapper.onKey(KEYCODE_BUTTON_START, down = true))
        mapper.onKey(KEYCODE_BUTTON_START, down = false)
        mapper.onKey(KEYCODE_BUTTON_X, down = false)
        assertEquals(0, mapper.keys())

        mapper.onKey(KEYCODE_BUTTON_START, down = true)
        assertEquals(GbaKeys.START, mapper.keys())
    }

    @Test
    fun hotkeyTapReachesGame() {
        val mapper = InputMapper(withHotkey())
        mapper.onKey(KEYCODE_BUTTON_SELECT, down = true)
        mapper.onKey(KEYCODE_BUTTON_SELECT, down = false)
        repeat(20) { assertEquals(GbaKeys.SELECT, mapper.peekKeys()) }
        repeat(3) { assertEquals(GbaKeys.SELECT, mapper.keys()) }
        assertEquals(0, mapper.keys())
    }

    @Test
    fun unboundKeyDuringHotkeyIsSwallowed() {
        val mapper = InputMapper(withHotkey())
        mapper.onKey(KEYCODE_BUTTON_SELECT, down = true)
        assertEquals(KeyResult.Consumed, mapper.onKey(KEYCODE_BUTTON_A, down = true))
        assertEquals(0, mapper.keys())
    }

    @Test
    fun actionKeyReleasedAfterHotkeyStaysSwallowed() {
        val mapper = InputMapper(withHotkey(fast = Binding.WithHotkey(KEYCODE_BUTTON_R1)).let { s ->
            // R1 can only hold one combo: fast-forward takes it from quick save.
            s
        })
        mapper.onKey(KEYCODE_BUTTON_SELECT, down = true)
        mapper.onKey(KEYCODE_BUTTON_R1, down = true)
        assertEquals(true, mapper.fastForward())
        mapper.onKey(KEYCODE_BUTTON_SELECT, down = false)
        assertEquals(true, mapper.fastForward())
        assertEquals(KeyResult.Consumed, mapper.onKey(KEYCODE_BUTTON_R1, down = false))
        assertEquals(false, mapper.fastForward())
        assertEquals(0, mapper.keys() and GbaKeys.R)
    }

    @Test
    fun heldGameKeysSurviveHotkeyPress() {
        val mapper = InputMapper(withHotkey())
        mapper.onKey(KEYCODE_DPAD_RIGHT, down = true)
        mapper.onKey(KEYCODE_BUTTON_SELECT, down = true)
        assertEquals(GbaKeys.RIGHT, mapper.keys() and GbaKeys.RIGHT)
    }

    @Test
    fun repeatsDoNotRefireActions() {
        val mapper = InputMapper()
        mapper.onKey(KEYCODE_BUTTON_L2, down = true)
        assertEquals(KeyResult.Consumed, mapper.onKey(KEYCODE_BUTTON_L2, down = true, repeatCount = 1))
    }

    @Test
    fun heldSlotHotkeyKeepsStepping() {
        val scheme = (withHotkey().assignAction(HotkeyAction.NEXT_SLOT, Binding.WithHotkey(KEYCODE_DPAD_RIGHT)) as Change.Done).scheme
        val mapper = InputMapper(scheme)
        mapper.onKey(KEYCODE_BUTTON_SELECT, down = true)
        val step = KeyResult.Action(HotkeyAction.NEXT_SLOT)
        assertEquals(step, mapper.onKey(KEYCODE_DPAD_RIGHT, down = true))
        assertEquals(step, mapper.onKey(KEYCODE_DPAD_RIGHT, down = true, repeatCount = 1))
        mapper.onKey(KEYCODE_BUTTON_SELECT, down = false)
        assertEquals(KeyResult.Consumed, mapper.onKey(KEYCODE_DPAD_RIGHT, down = true, repeatCount = 2))
    }

    @Test
    fun releaseAllClearsHotkeyState() {
        val mapper = InputMapper(withHotkey())
        mapper.onKey(KEYCODE_BUTTON_SELECT, down = true)
        mapper.releaseAll()
        mapper.onKey(KEYCODE_BUTTON_A, down = true)
        assertEquals(GbaKeys.A, mapper.keys())
    }

    @Test
    fun releaseAllLiftsHeldKeysAndFastForward() {
        val mapper = InputMapper()
        mapper.onKey(KEYCODE_BUTTON_B, down = true)
        mapper.onKey(KEYCODE_DPAD_LEFT, down = true)
        mapper.onKey(KEYCODE_BUTTON_R2, down = true)
        mapper.releaseAll()
        assertEquals(0, mapper.keys())
        assertEquals(false, mapper.fastForward())
    }

    private companion object {
        /** Past InputMapper's release grace. */
        const val AFTER_GRACE = 200_000_000L
    }
}
