package com.khumam.gbaduo.controls

import android.content.Context
import android.view.KeyEvent
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.GbaKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class PadPrefsTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Before fun reset() {
        context.getSharedPreferences("controls", 0).edit().clear().commit()
    }

    private fun swapped(): ControlScheme =
        (ControlScheme.DEFAULT.assignButton(GbaKeys.A, KeyEvent.KEYCODE_BUTTON_B) as Change.Done).scheme

    @Test fun aControllerWithoutItsOwnSetupPlaysWithAnyControllers() {
        ControlPrefs.save(context, swapped())
        assertFalse(ControlPrefs.hasPad(context, "xbox"))
        assertEquals(swapped(), ControlPrefs.load(context, null, "xbox"))
    }

    @Test fun ownSetupStartsAsACopyAndThenStandsApart() {
        ControlPrefs.save(context, swapped())
        ControlPrefs.startOwn(context, Console.SNES)
        ControlPrefs.startPad(context, "xbox")
        assertTrue(ControlPrefs.hasPad(context, "xbox"))
        assertTrue(ControlPrefs.hasOwn(context, Console.SNES, "xbox"))
        ControlPrefs.save(context, ControlScheme.DEFAULT, pad = "xbox")
        assertEquals(ControlScheme.DEFAULT, ControlPrefs.load(context, Console.GBA, "xbox"))
        assertEquals(swapped(), ControlPrefs.load(context, Console.GBA))
        ControlPrefs.dropPad(context, "xbox")
        assertFalse(ControlPrefs.hasPad(context, "xbox"))
        assertFalse(ControlPrefs.hasOwn(context, Console.SNES, "xbox"))
        assertTrue(ControlPrefs.hasOwn(context, Console.SNES))
    }
}
