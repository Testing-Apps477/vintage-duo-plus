package com.khumam.gbaduo.controls

import android.view.KeyEvent.KEYCODE_BUTTON_L2
import android.view.KeyEvent.KEYCODE_BUTTON_X
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.GbaKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsoleProfileTest {
    @Test
    fun gbaProfileFreesXAndY() {
        val gba = ControlScheme.defaultFor(Console.GBA)
        assertFalse(GbaKeys.X in gba.buttons)
        assertFalse(GbaKeys.Y in gba.buttons)
        assertNull(gba.gameBitFor(KEYCODE_BUTTON_X))
        val change = gba.assignAction(HotkeyAction.CHEATS, Binding.Single(KEYCODE_BUTTON_X))
        assertEquals(Binding.Single(KEYCODE_BUTTON_X), (change as Change.Done).scheme.actions[HotkeyAction.CHEATS])
    }

    @Test
    fun ps1ProfileListsL2AndR2() {
        val ps1 = ControlScheme.defaultFor(Console.PSX)
        assertEquals(KEYCODE_BUTTON_L2, ps1.buttons[GbaKeys.L2])
        assertTrue(GbaKeys.L2 in ps1.listedButtons && GbaKeys.R2 in ps1.listedButtons)
        assertEquals(GAME_BUTTONS, ControlScheme.DEFAULT.listedButtons)
    }

    @Test
    fun consoleProfilesRoundTrip() {
        for (console in Console.entries) {
            val scheme = ControlScheme.defaultFor(console)
            assertEquals(console.name, scheme, ControlSchemeJson.decode(ControlSchemeJson.encode(scheme), console))
        }
    }

    @Test
    fun brokenConsoleProfileFallsBackToThatConsolesDefaults() {
        assertEquals(ControlScheme.defaultFor(Console.PSX), ControlSchemeJson.decode("{", Console.PSX))
    }
}
