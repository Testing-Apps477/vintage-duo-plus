package com.khumam.gbaduo.controls

import android.view.KeyEvent.KEYCODE_BUTTON_L2
import android.view.KeyEvent.KEYCODE_BUTTON_R2
import android.view.KeyEvent.KEYCODE_BUTTON_THUMBL
import android.view.KeyEvent.KEYCODE_BUTTON_THUMBR
import com.khumam.gbaduo.emu.Console
import com.khumam.gbaduo.emu.GbaKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class ConsoleSchemeTest {
    @Test
    fun otherConsolesKeepTheScheme() {
        val scheme = ControlScheme.DEFAULT
        assertSame(scheme, scheme.forConsole(Console.SNES))
        assertSame(scheme, scheme.forConsole(Console.NDS))
    }

    @Test
    fun ps1GetsL2AndR2AndMovesTheHotkeysToTheSticks() {
        val scheme = ControlScheme.DEFAULT.forConsole(Console.PSX)
        assertEquals(KEYCODE_BUTTON_L2, scheme.buttons[GbaKeys.L2])
        assertEquals(KEYCODE_BUTTON_R2, scheme.buttons[GbaKeys.R2])
        assertEquals(Binding.Single(KEYCODE_BUTTON_THUMBL), scheme.actions[HotkeyAction.QUICK_MENU])
        assertEquals(Binding.Single(KEYCODE_BUTTON_THUMBR), scheme.actions[HotkeyAction.FAST_FORWARD])
    }

    @Test
    fun ps1LeavesL2AloneWhenAGameButtonUsesIt() {
        val remapped = (ControlScheme.DEFAULT.assignButton(GbaKeys.A, KEYCODE_BUTTON_L2) as Change.Done).scheme
        val scheme = remapped.forConsole(Console.PSX)
        assertEquals(null, scheme.buttons[GbaKeys.L2])
        assertEquals(KEYCODE_BUTTON_R2, scheme.buttons[GbaKeys.R2])
    }

    @Test
    fun n64ZCanBeOnBothTriggers() {
        val scheme = (ControlScheme.defaultFor(Console.N64).addButton(GbaKeys.L2, KEYCODE_BUTTON_R2) as Change.Done).scheme
        assertEquals(GbaKeys.L2, scheme.gameBitFor(KEYCODE_BUTTON_L2))
        assertEquals(GbaKeys.L2, scheme.gameBitFor(KEYCODE_BUTTON_R2))
    }

    @Test
    fun aConsolesOwnButtonWinsOverAnAddedKey() {
        val global = (ControlScheme.DEFAULT.addButton(GbaKeys.L, KEYCODE_BUTTON_L2) as Change.Done).scheme
        val scheme = global.forConsole(Console.N64)
        assertEquals(GbaKeys.L2, scheme.gameBitFor(KEYCODE_BUTTON_L2))
        assertEquals(emptyMap<Int, List<Int>>(), scheme.more)
    }
}
